package pe.lendix.loans.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.springframework.stereotype.Component;

/** Builds a deterministic installment schedule without persistence concerns. */
@Component
public class LoanScheduleCalculator {
    private final LoanTermsCalculator termsCalculator;

    public LoanScheduleCalculator(LoanTermsCalculator termsCalculator) {
        this.termsCalculator = termsCalculator;
    }

    public List<InstallmentDraft> calculate(BigDecimal principal, BigDecimal interestPerInstallment,
                                             String ratePeriod, int termCount, LocalDate firstDueDate,
                                             String frequency) {
        BigDecimal principalPart = principal.divide(BigDecimal.valueOf(termCount), 2, RoundingMode.HALF_UP);
        boolean totalRate = "TOTAL".equalsIgnoreCase(ratePeriod);
        BigDecimal totalInterest = totalRate
                ? interestPerInstallment.multiply(BigDecimal.valueOf(termCount))
                : interestPerInstallment;
        BigDecimal roundedPrincipal = principal.divide(BigDecimal.valueOf(termCount), 0, RoundingMode.DOWN);
        BigDecimal roundedInterest = totalInterest.divide(BigDecimal.valueOf(termCount), 0, RoundingMode.DOWN);
        BigDecimal principalRemainder = principal.subtract(roundedPrincipal.multiply(BigDecimal.valueOf(termCount)));
        BigDecimal interestRemainder = totalInterest.subtract(roundedInterest.multiply(BigDecimal.valueOf(termCount)));

        return IntStream.rangeClosed(1, termCount).mapToObj(number -> {
            boolean last = number == termCount;
            BigDecimal installmentPrincipal = totalRate
                    ? roundedPrincipal.add(last ? principalRemainder : BigDecimal.ZERO) : principalPart;
            BigDecimal installmentInterest = totalRate
                    ? roundedInterest.add(last ? interestRemainder : BigDecimal.ZERO) : interestPerInstallment;
            return new InstallmentDraft(number,
                    termsCalculator.dueDate(firstDueDate, frequency, number - 1),
                    installmentPrincipal, installmentInterest,
                    installmentPrincipal.add(installmentInterest));
        }).toList();
    }

    public record InstallmentDraft(int number, LocalDate dueDate, BigDecimal principalDue,
                                   BigDecimal interestDue, BigDecimal amountDue) {}
}
