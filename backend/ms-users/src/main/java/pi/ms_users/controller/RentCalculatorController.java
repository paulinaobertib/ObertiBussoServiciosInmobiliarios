package pi.ms_users.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import pi.ms_users.dto.rentcalc.RentCalculationDTO;
import pi.ms_users.rentcalc.RentCalculationPdf;
import pi.ms_users.service.interf.IRentCalculatorService;

import java.math.BigDecimal;
import java.time.LocalDate;

// calculadora de actualizacion de alquileres (solo admin)
@RestController
@RequestMapping("/rentCalculator")
@RequiredArgsConstructor
public class RentCalculatorController {

    private final IRentCalculatorService rentCalculatorService;

    private final RentCalculationPdf rentCalculationPdf;

    @PreAuthorize("hasRole('admin')")
    @GetMapping("/calculate")
    public ResponseEntity<RentCalculationDTO> calculate(@RequestParam BigDecimal amount,
                                                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                                        @RequestParam int months,
                                                        @RequestParam String index,
                                                        @RequestParam(required = false) Integer ipcLag) {
        return ResponseEntity.ok(rentCalculatorService.calculate(amount, startDate, months, index, ipcLag));
    }

    // el mismo calculo en PDF, con la explicacion de cada aumento
    @PreAuthorize("hasRole('admin')")
    @GetMapping("/pdf")
    public ResponseEntity<byte[]> pdf(@RequestParam BigDecimal amount,
                                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                      @RequestParam int months,
                                      @RequestParam String index,
                                      @RequestParam(required = false) Integer ipcLag) {
        RentCalculationDTO result = rentCalculatorService.calculate(amount, startDate, months, index, ipcLag);
        String fileName = "Actualizacion-alquiler-" + result.getIndex() + "-" + startDate + ".pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName).build().toString())
                .body(rentCalculationPdf.render(result));
    }
}
