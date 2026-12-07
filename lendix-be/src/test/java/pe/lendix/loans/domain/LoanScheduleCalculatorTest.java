package pe.lendix.loans.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class LoanScheduleCalculatorTest {
    private final LoanScheduleCalculator calculator = new LoanScheduleCalculator(new LoanTermsCalculator());

    @Test
    void putsRoundingRemainderOnTheLastInstallment() {
        var schedule = calculator.calculate(new BigDecimal("100.00"), new BigDecimal("10.00"), "TOTAL", 3,
                LocalDate.of(2026, 1, 1), "MONTHLY");
        assertEquals(new BigDecimal("33"), schedule.get(0).principalDue());
        assertEquals(new BigDecimal("34.00"), schedule.get(2).principalDue());
        // For TOTAL, the calculator receives the per-installment interest
        // produced by LoanTermsCalculator (10.00 x 3 = 30.00 total interest).
        assertEquals(new BigDecimal("130.00"), schedule.stream().map(LoanScheduleCalculator.InstallmentDraft::amountDue).reduce(BigDecimal.ZERO, BigDecimal::add));
    }
}
