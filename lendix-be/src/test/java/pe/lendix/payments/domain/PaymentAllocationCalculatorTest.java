package pe.lendix.payments.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaymentAllocationCalculatorTest {
    private final PaymentAllocationCalculator calculator = new PaymentAllocationCalculator();

    @Test
    void paysInterestBeforePrincipalAndContinuesToNextInstallment() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        var plan = calculator.calculate(List.of(
                new PaymentAllocationCalculator.InstallmentBalance(first, new BigDecimal("60"), BigDecimal.ZERO, new BigDecimal("10"), BigDecimal.ZERO, "PENDING"),
                new PaymentAllocationCalculator.InstallmentBalance(second, new BigDecimal("40"), BigDecimal.ZERO, new BigDecimal("5"), BigDecimal.ZERO, "PENDING")
        ), new BigDecimal("70"), null);

        assertEquals(new BigDecimal("55"), plan.principalPaid());
        assertEquals(new BigDecimal("15"), plan.interestPaid());
        assertEquals(2, plan.allocations().size());
        assertEquals(new BigDecimal("60"), plan.allocations().get(0).amount());
        assertEquals(new BigDecimal("10"), plan.allocations().get(0).interest());
    }
}
