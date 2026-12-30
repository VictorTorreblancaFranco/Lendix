package pe.lendix.loans.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/** Pure domain rules for loan totals and installment dates. */
@Component
public class LoanTermsCalculator {
    public LoanTerms calculate(BigDecimal principal, BigDecimal annualRate, String ratePeriod,
                               int termCount, String paymentFrequency) {
        String period = ratePeriod == null ? "MONTHLY" : ratePeriod.toUpperCase();
        String frequency = paymentFrequency == null ? "MONTHLY" : paymentFrequency.toUpperCase();
        BigDecimal totalInterest = principal.multiply(annualRate).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal factor = switch (frequency) {
            case "WEEKLY" -> BigDecimal.valueOf(0.25);
            case "BIWEEKLY" -> BigDecimal.valueOf(0.5);
            case "DAILY" -> BigDecimal.ONE.divide(BigDecimal.valueOf(30), 6, RoundingMode.HALF_UP);
            default -> BigDecimal.ONE;
        };
        BigDecimal interestPerInstallment = "TOTAL".equals(period)
                ? totalInterest.divide(BigDecimal.valueOf(termCount), 2, RoundingMode.HALF_UP)
                : totalInterest.multiply(factor).setScale(2, RoundingMode.HALF_UP);
        BigDecimal effectiveTotalInterest = "TOTAL".equals(period)
                ? totalInterest : interestPerInstallment.multiply(BigDecimal.valueOf(termCount));
        BigDecimal totalDue = principal.add(effectiveTotalInterest);
        return new LoanTerms(period, frequency, interestPerInstallment, effectiveTotalInterest, totalDue);
    }

    public LocalDate dueDate(LocalDate firstDueDate, String frequency, int offset) {
        return switch ((frequency == null ? "MONTHLY" : frequency).toUpperCase()) {
            case "DAILY" -> firstDueDate.plusDays(offset);
            case "WEEKLY" -> firstDueDate.plusWeeks(offset);
            case "BIWEEKLY" -> firstDueDate.plusWeeks(offset * 2L);
            default -> firstDueDate.plusMonths(offset);
        };
    }

    public record LoanTerms(String ratePeriod, String paymentFrequency,
                            BigDecimal interestPerInstallment, BigDecimal totalInterest,
                            BigDecimal totalDue) {}
}
