package pi.ms_users.rentcalc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.NavigableMap;

// series oficiales de los indices de actualizacion de alquileres
public interface IndexDataSource {

    String IPC_INDEC = "INDEC – Índice de Precios al Consumidor, nivel general nacional (base dic. 2016)";
    String IPC_BCRA = "INDEC – inflación mensual publicada por el BCRA (datos.gob.ar no respondió)";

    // IPC nacional nivel general (INDEC), un valor por mes
    NavigableMap<YearMonth, BigDecimal> ipc();

    // de donde salio el ultimo IPC devuelto
    default String ipcSource() {
        return IPC_INDEC;
    }

    // Indice para Contratos de Locacion (BCRA), un valor por dia desde 1/7/2020
    NavigableMap<LocalDate, BigDecimal> icl();
}
