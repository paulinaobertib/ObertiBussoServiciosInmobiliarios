package pi.ms_users.rentcalc;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import pi.ms_users.dto.rentcalc.RentCalculationDTO;
import pi.ms_users.dto.rentcalc.RentPeriodDTO;
import pi.ms_users.receipt.NumberToWordsEs;
import pi.ms_users.receipt.ReceiptIssuerProperties;
import pi.ms_users.receipt.ReceiptPdfRenderer;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

// PDF de la calculadora: el resultado con la explicacion de cada aumento
@Component
@RequiredArgsConstructor
public class RentCalculationPdf {

    private static final Locale ES_AR = Locale.forLanguageTag("es-AR");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter LONG = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", ES_AR);

    private final ReceiptPdfRenderer renderer;

    private final ReceiptIssuerProperties issuer;

    public record Row(int number, String date, String fromLabel, String fromValue, String toLabel, String toValue,
                      String factor, String variation, String previous, String amount, String accumulated,
                      boolean pending, String pendingReason, String months) {
    }

    public byte[] render(RentCalculationDTO r) {
        boolean ipc = "IPC".equals(r.getIndex());
        List<Row> rows = new ArrayList<>();
        BigDecimal previous = r.getInitialAmount();
        for (RentPeriodDTO p : r.getPeriods()) {
            if (p.isPending()) {
                rows.add(new Row(p.getNumber(), DAY.format(p.getDate()), p.getFromLabel(), number(p.getFromValue()), p.getToLabel(),
                        "—", "—", "—", money(previous), "—", "—", true, p.getPendingReason(), null));
                continue;
            }
            BigDecimal factor = p.getToValue().divide(p.getFromValue(), MathContext.DECIMAL64).setScale(6, RoundingMode.HALF_UP);
            String months = p.getMonths().isEmpty() ? null : p.getMonths().stream()
                    .map(m -> m.label() + " " + percent(m.percent()))
                    .collect(Collectors.joining(" · "));
            rows.add(new Row(p.getNumber(), DAY.format(p.getDate()), p.getFromLabel(), number(p.getFromValue()), p.getToLabel(),
                    number(p.getToValue()), number(factor), percent(p.getVariationPercent()), money(previous), money(p.getAmount()),
                    percent(p.getAccumulatedPercent()), false, null, months));
            previous = p.getAmount();
        }

        LocalDate today = r.getCalculatedOn() != null ? r.getCalculatedOn() : LocalDate.now(ZoneId.of("America/Argentina/Cordoba"));
        RentPeriodDTO next = r.getPeriods().stream().filter(p -> p.getDate().isAfter(today)).findFirst().orElse(null);
        String nextText = next == null ? "—"
                : next.isPending() ? DAY.format(next.getDate()) + ": " + next.getPendingReason()
                : DAY.format(next.getDate()) + ": " + money(next.getAmount()) + " (" + percent(next.getVariationPercent()) + ")";

        Map<String, Object> vars = Map.ofEntries(
                Map.entry("logo", renderer.imageDataUri("logo.png")),
                Map.entry("indexName", ipc ? "IPC – Índice de Precios al Consumidor (INDEC)" : "ICL – Índice para Contratos de Locación (BCRA)"),
                Map.entry("frequency", frequency(r.getMonths())),
                Map.entry("initial", money(r.getInitialAmount())),
                Map.entry("start", DAY.format(r.getStartDate())),
                Map.entry("current", money(r.getCurrentAmount())),
                Map.entry("accumulated", percent(r.getAccumulatedPercent())),
                Map.entry("next", nextText),
                Map.entry("method", method(r, ipc)),
                Map.entry("example", example(rows, ipc)),
                Map.entry("rows", rows),
                Map.entry("ipc", ipc),
                Map.entry("source", r.getSource()),
                Map.entry("dataUpdatedTo", r.getDataUpdatedTo()),
                Map.entry("generated", LONG.format(today)),
                Map.entry("footerLeft", issuer.getInmobiliariaName() + " · " + issuer.getAddress() + ", " + issuer.getCity()),
                Map.entry("footerRight", issuer.getWebsite()));
        return renderer.render("rentcalc/rent-calculation", vars);
    }

    private static String method(RentCalculationDTO r, boolean ipc) {
        String each = frequency(r.getMonths()).toLowerCase(ES_AR);
        if (ipc) {
            String lag = r.getIpcLag() != null && r.getIpcLag() == 1
                    ? "hasta el mes anterior al de cada aumento"
                    : "hasta el último mes publicado por el INDEC al momento de cada aumento (el de dos meses antes, porque el IPC de cada mes se publica a mediados del mes siguiente)";
            return "El alquiler se actualiza en forma " + each + " según la variación del Índice de Precios al Consumidor (IPC) "
                    + "nivel general que publica el INDEC. En cada aumento se toma la variación acumulada de los últimos "
                    + r.getMonths() + (r.getMonths() == 1 ? " mes" : " meses") + ", " + lag + ". "
                    + "El nuevo alquiler es el alquiler anterior multiplicado por el coeficiente: IPC final ÷ IPC inicial.";
        }
        return "El alquiler se actualiza en forma " + each + " según el Índice para Contratos de Locación (ICL) que publica "
                + "diariamente el Banco Central. En cada aumento se divide el ICL del día del aumento por el ICL del día del "
                + "aumento anterior (o del inicio del contrato, en el primero), y el alquiler anterior se multiplica por ese coeficiente.";
    }

    // HTML: los numeros van en un span que no se corta de renglon
    private static String example(List<Row> rows, boolean ipc) {
        Row first = rows.stream().filter(x -> !x.pending()).findFirst().orElse(null);
        if (first == null) return null;
        String idx = ipc ? "IPC " : "ICL ";
        return "Ejemplo, aumento " + first.number() + " (" + first.date() + "): " + idx + esc(first.toLabel()) + " " + nb(first.toValue())
                + " ÷ " + idx + esc(first.fromLabel()) + " " + nb(first.fromValue()) + " = coeficiente " + nb(first.factor())
                + " " + nb("(" + first.variation() + ")") + ". " + nb(first.previous()) + " × " + nb(first.factor()) + " = <b>"
                + nb(first.amount()) + "</b>.";
    }

    private static String nb(String s) {
        return "<span style=\"white-space: nowrap;\">" + esc(s) + "</span>";
    }

    private static String esc(String s) {
        return org.springframework.web.util.HtmlUtils.htmlEscape(s, "UTF-8");
    }

    private static String frequency(int months) {
        return switch (months) {
            case 1 -> "Mensual";
            case 2 -> "Bimestral";
            case 3 -> "Trimestral";
            case 4 -> "Cuatrimestral";
            case 6 -> "Semestral";
            case 12 -> "Anual";
            default -> "Cada " + months + " meses";
        };
    }

    private static String money(BigDecimal v) {
        return v == null ? "—" : "$ " + NumberToWordsEs.formatAmount(v);
    }

    private static String percent(BigDecimal v) {
        if (v == null) return "—";
        DecimalFormat f = new DecimalFormat("#,##0.00", symbols());
        return (v.signum() >= 0 ? "+" : "") + f.format(v) + "%";
    }

    private static String number(BigDecimal v) {
        if (v == null) return "—";
        return new DecimalFormat("#,##0.######", symbols()).format(v);
    }

    private static DecimalFormatSymbols symbols() {
        DecimalFormatSymbols s = new DecimalFormatSymbols();
        s.setGroupingSeparator('.');
        s.setDecimalSeparator(',');
        return s;
    }
}
