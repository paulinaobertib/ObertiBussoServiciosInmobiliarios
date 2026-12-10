package pi.ms_users.rentcalc;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.ws.rs.ServiceUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;

import java.math.BigDecimal;
import java.time.*;
import java.util.Collections;
import java.util.NavigableMap;
import java.util.TreeMap;

// INDEC (via datos.gob.ar) y BCRA; se guardan en memoria unas horas para no consultar en cada calculo
@Slf4j
@Component
public class OfficialIndexDataSource implements IndexDataSource {

    static final LocalDate ICL_START = LocalDate.of(2020, 7, 1);

    private final String ipcUrl;
    private final String bcraUrl;
    private final Duration ttl;
    // si se uso la fuente alternativa se vuelve a probar la principal antes
    private final Duration fallbackTtl;

    private final WebClient webClient = WebClient.builder()
            .exchangeStrategies(ExchangeStrategies.builder()
                    .codecs(c -> c.defaultCodecs().maxInMemorySize(4 * 1024 * 1024))
                    .build())
            .build();

    private volatile Cached<YearMonth> ipcCache;
    private volatile Cached<LocalDate> iclCache;

    private record Cached<K>(NavigableMap<K, BigDecimal> data, Instant fetchedAt, String source, Duration ttl) {
        boolean fresh() {
            return fetchedAt.plus(ttl).isAfter(Instant.now());
        }
    }

    public OfficialIndexDataSource(
            @Value("${rent-calculator.ipc-url:https://apis.datos.gob.ar/series/api/series/?ids=148.3_INIVELNAL_DICI_M_26&limit=1000&format=json}") String ipcUrl,
            @Value("${rent-calculator.bcra-url:https://api.bcra.gob.ar/estadisticas/v4.0/monetarias/40}") String bcraUrl,
            @Value("${rent-calculator.cache-hours:6}") long cacheHours) {
        this.fallbackTtl = Duration.ofHours(1);
        this.ipcUrl = ipcUrl;
        this.bcraUrl = bcraUrl;
        this.ttl = Duration.ofHours(cacheHours);
    }

    @Override
    public NavigableMap<YearMonth, BigDecimal> ipc() {
        return ipcCached().data();
    }

    @Override
    public String ipcSource() {
        Cached<YearMonth> c = ipcCache;
        return c != null ? c.source() : IPC_INDEC;
    }

    // primero la serie del INDEC en datos.gob.ar; si no responde, la inflacion mensual del BCRA
    private Cached<YearMonth> ipcCached() {
        Cached<YearMonth> c = ipcCache;
        if (c != null && c.fresh()) return c;
        synchronized (this) {
            c = ipcCache;
            if (c != null && c.fresh()) return c;
            try {
                ipcCache = new Cached<>(fetchIpc(), Instant.now(), IPC_INDEC, ttl);
            } catch (Exception e) {
                log.warn("No se pudo leer el IPC de datos.gob.ar, se usa el BCRA", e);
                try {
                    ipcCache = new Cached<>(fetchIpcFromBcra(), Instant.now(), IPC_BCRA, fallbackTtl);
                } catch (Exception e2) {
                    // si tampoco responde se sigue usando lo ultimo que se tenia
                    log.warn("Tampoco se pudo leer la inflacion del BCRA", e2);
                    if (c != null) return c;
                    throw new ServiceUnavailableException("No se pudieron obtener los datos del IPC (INDEC). Probá de nuevo en unos minutos.");
                }
            }
            return ipcCache;
        }
    }

    @Override
    public NavigableMap<LocalDate, BigDecimal> icl() {
        Cached<LocalDate> c = iclCache;
        if (c != null && c.fresh()) return c.data();
        synchronized (this) {
            c = iclCache;
            if (c != null && c.fresh()) return c.data();
            try {
                iclCache = new Cached<>(fetchIcl(), Instant.now(), "BCRA", ttl);
            } catch (Exception e) {
                log.warn("No se pudo actualizar el ICL", e);
                if (c != null) return c.data();
                throw new ServiceUnavailableException("No se pudieron obtener los datos del ICL (BCRA). Probá de nuevo en unos minutos.");
            }
            return iclCache.data();
        }
    }

    private JsonNode get(String url) {
        return webClient.get().uri(url).retrieve().bodyToMono(JsonNode.class).block(Duration.ofSeconds(15));
    }

    // {"data": [["2026-10-01", 12785.93], ...]}
    private NavigableMap<YearMonth, BigDecimal> fetchIpc() {
        JsonNode root = get(ipcUrl);
        TreeMap<YearMonth, BigDecimal> map = new TreeMap<>();
        for (JsonNode row : root.path("data")) {
            if (row.size() < 2 || row.get(1).isNull()) continue;
            map.put(YearMonth.from(LocalDate.parse(row.get(0).asText())), row.get(1).decimalValue());
        }
        if (map.isEmpty()) throw new IllegalStateException("IPC vacio");
        return Collections.unmodifiableNavigableMap(map);
    }

    // variable 27 del BCRA: inflacion mensual (%) del INDEC con un decimal. Se arma un indice
    // encadenando las variaciones (base 100), que es lo unico que importa para los cocientes
    NavigableMap<YearMonth, BigDecimal> fetchIpcFromBcra() {
        JsonNode root = get(bcraUrl.replaceAll("/\\d+$", "/27") + "?desde=2016-12-01&limit=1000");
        TreeMap<YearMonth, BigDecimal> monthly = new TreeMap<>();
        for (JsonNode result : root.path("results")) {
            for (JsonNode d : result.path("detalle")) {
                monthly.put(YearMonth.from(LocalDate.parse(d.path("fecha").asText())), d.path("valor").decimalValue());
            }
        }
        return chain(monthly);
    }

    public static NavigableMap<YearMonth, BigDecimal> chain(NavigableMap<YearMonth, BigDecimal> monthlyPercent) {
        if (monthlyPercent.isEmpty()) throw new IllegalStateException("Inflacion mensual vacia");
        TreeMap<YearMonth, BigDecimal> index = new TreeMap<>();
        BigDecimal value = BigDecimal.valueOf(100);
        YearMonth prev = null;
        for (var e : monthlyPercent.entrySet()) {
            // si falta un mes la cadena se corta: se empieza de nuevo para no inventar datos
            if (prev != null && !e.getKey().equals(prev.plusMonths(1))) {
                index.clear();
                value = BigDecimal.valueOf(100);
            } else if (prev != null) {
                value = value.multiply(BigDecimal.ONE.add(e.getValue().movePointLeft(2)), java.math.MathContext.DECIMAL64);
            }
            index.put(e.getKey(), value);
            prev = e.getKey();
        }
        return Collections.unmodifiableNavigableMap(index);
    }

    // la API del BCRA devuelve hasta 1000 filas: se pide por tramos de un año
    private NavigableMap<LocalDate, BigDecimal> fetchIcl() {
        TreeMap<LocalDate, BigDecimal> map = new TreeMap<>();
        LocalDate end = LocalDate.now(ZoneId.of("America/Argentina/Cordoba")).plusDays(60);
        for (LocalDate from = ICL_START; !from.isAfter(end); from = from.plusYears(1)) {
            LocalDate to = from.plusYears(1).minusDays(1);
            JsonNode root = get(bcraUrl + "?desde=" + from + "&hasta=" + (to.isAfter(end) ? end : to) + "&limit=1000");
            for (JsonNode result : root.path("results")) {
                for (JsonNode d : result.path("detalle")) {
                    map.put(LocalDate.parse(d.path("fecha").asText()), d.path("valor").decimalValue());
                }
            }
        }
        if (map.isEmpty()) throw new IllegalStateException("ICL vacio");
        return Collections.unmodifiableNavigableMap(map);
    }
}
