package pi.ms_users.rentcalcTest;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import pi.ms_users.dto.rentcalc.RentCalculationDTO;
import pi.ms_users.receipt.ReceiptIssuerProperties;
import pi.ms_users.receipt.ReceiptPdfRenderer;
import pi.ms_users.rentcalc.RentCalculationPdf;

import javax.imageio.ImageIO;
import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class RentCalculationPdfTest {

    static RentCalculationPdf pdf() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode("HTML");
        resolver.setCharacterEncoding("UTF-8");
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        ReceiptIssuerProperties props = new ReceiptIssuerProperties(
                "Oberti Busso Servicios Inmobiliarios", "Luis María Oberti", "Corredor Público", "Luis María Oberti",
                "Padre Luis Galeano n° 1.910 – Local 2", "Córdoba", "Corredor Público · Mat. 04-2101",
                "www.inmobiliariaobertibusso.com.ar", "", "");
        return new RentCalculationPdf(new ReceiptPdfRenderer(engine), props);
    }

    private static String text(byte[] bytes) throws Exception {
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            String dir = System.getProperty("receipts.sample.dir");
            if (dir != null) {
                new File(dir).mkdirs();
                Files.write(new File(dir, "calculo-ipc.pdf").toPath(), bytes);
                for (int i = 0; i < doc.getNumberOfPages(); i++) {
                    ImageIO.write(new PDFRenderer(doc).renderImageWithDPI(i, 100), "png", new File(dir, "calculo-ipc-" + (i + 1) + ".png"));
                }
            }
            return new PDFTextStripper().getText(doc).replaceAll("\\s+", " ");
        }
    }

    @Test
    void ipcPdfExplainsEachIncrease() throws Exception {
        // el mismo calculo que la calculadora, con los datos de prueba del service test
        RentCalculationDTO r = RentCalculatorServiceTest.service(LocalDate.of(2026, 11, 18))
                .calculate(new BigDecimal("500000"), LocalDate.of(2025, 3, 1), 3, "IPC", null);

        String t = text(pdf().render(r));

        assertTrue(t.contains("ACTUALIZACIÓN DE ALQUILER"));
        assertTrue(t.contains("Trimestral"));
        // los titulos tienen letter-spacing: pdfbox los extrae con espacios
        assertTrue(t.replace(" ", "").contains("CÓMOSECALCULA"));
        assertTrue(t.contains("IPC final ÷ IPC inicial"));
        assertTrue(t.contains("Ejemplo, aumento 1 (01/06/2025)"));
        assertTrue(t.contains("Inflación mensual"));
        assertTrue(t.contains("$ 500.000"));
        // proximo aumento: 1/12/2026 con el IPC de octubre, ya publicado
        assertTrue(t.contains("01/12/2026: $"));
    }

    @Test
    void iclPdfHasNoMonthlyBreakdown() throws Exception {
        RentCalculationDTO r = RentCalculatorServiceTest.service(LocalDate.of(2026, 11, 18))
                .calculate(new BigDecimal("200000"), LocalDate.of(2025, 11, 18), 6, "ICL", null);

        String t = text(pdf().render(r));

        assertTrue(t.contains("Semestral"));
        assertTrue(t.contains("ICL del día del aumento"));
        assertFalse(t.contains("Inflación mensual"));
    }
}
