package pe.lendix.loans.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class LoanTermsCalculatorTest {
    private final LoanTermsCalculator calculator = new LoanTermsCalculator();

    @Test
    void calculatesMonthlyTotalWithoutFloatingPointDrift() {
        var terms = calculator.calculate(new BigDecimal("400.00"), new BigDecimal("30.00"), "MONTHLY", 4, "MONTHLY");
        assertEquals(new BigDecimal("480.00"), terms.totalInterest());
        assertEquals(new BigDecimal("880.00"), terms.totalDue());
    }

    @Test
    void calculatesInstallmentDatesByFrequency() {
        var first = LocalDate.of(2026, 1, 1);
        assertEquals(LocalDate.of(2026, 1, 15), calculator.dueDate(first, "BIWEEKLY", 1));
    }

    @Test
    void calculatesEightWeeklyInstallmentsFromTheBackendRule() {
        var terms = calculator.calculate(new BigDecimal("700.00"), new BigDecimal("25.00"), "MONTHLY", 8, "WEEKLY");
        assertEquals(new BigDecimal("350.00"), terms.totalInterest());
        assertEquals(new BigDecimal("1050.00"), terms.totalDue());
        assertEquals(new BigDecimal("43.75"), terms.interestPerInstallment());
    }
}
