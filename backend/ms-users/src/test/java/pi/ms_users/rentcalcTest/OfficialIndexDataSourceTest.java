package pi.ms_users.rentcalcTest;

import org.junit.jupiter.api.Test;
import pi.ms_users.rentcalc.OfficialIndexDataSource;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.NavigableMap;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class OfficialIndexDataSourceTest {

    @Test
    void chainBuildsAnIndexFromMonthlyInflation() {
        TreeMap<YearMonth, BigDecimal> monthly = new TreeMap<>();
        monthly.put(YearMonth.of(2025, 1), new BigDecimal("2.2"));
        monthly.put(YearMonth.of(2025, 2), new BigDecimal("2.4"));
        monthly.put(YearMonth.of(2025, 3), new BigDecimal("3.7"));

        NavigableMap<YearMonth, BigDecimal> index = OfficialIndexDataSource.chain(monthly);

        assertEquals(0, new BigDecimal("100").compareTo(index.get(YearMonth.of(2025, 1))));
        // ene -> mar = 1,024 x 1,037
        BigDecimal ratio = index.get(YearMonth.of(2025, 3)).divide(index.get(YearMonth.of(2025, 1)), 6, RoundingMode.HALF_UP);
        assertEquals(new BigDecimal("1.061888"), ratio);
    }

    @Test
    void chainRestartsWhenAMonthIsMissing() {
        TreeMap<YearMonth, BigDecimal> monthly = new TreeMap<>();
        monthly.put(YearMonth.of(2025, 1), new BigDecimal("2"));
        monthly.put(YearMonth.of(2025, 3), new BigDecimal("3"));
        monthly.put(YearMonth.of(2025, 4), new BigDecimal("4"));

        NavigableMap<YearMonth, BigDecimal> index = OfficialIndexDataSource.chain(monthly);

        // no se inventa febrero: la serie arranca en marzo
        assertEquals(YearMonth.of(2025, 3), index.firstKey());
        assertEquals(2, index.size());
    }

    @Test
    void chainWithoutDataFails() {
        assertThrows(IllegalStateException.class, () -> OfficialIndexDataSource.chain(new TreeMap<>()));
    }
}
