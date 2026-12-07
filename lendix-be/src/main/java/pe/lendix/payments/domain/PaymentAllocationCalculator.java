package pe.lendix.payments.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Applies payments to installments, prioritizing interest before principal. */
@Component
public class PaymentAllocationCalculator {
    public AllocationPlan calculate(List<InstallmentBalance> installments, BigDecimal paymentAmount,
                                    UUID selectedInstallmentId) {
        int start = findStart(installments, selectedInstallmentId);
        if (installments.isEmpty() || start >= installments.size()) {
            throw new IllegalArgumentException("No hay cuotas pendientes para este préstamo");
        }

        BigDecimal remainingTotal = installments.subList(start, installments.size()).stream()
                .map(InstallmentBalance::remaining)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (paymentAmount.compareTo(remainingTotal) > 0) {
            throw new IllegalArgumentException("El pago supera el saldo programado del préstamo");
        }

        BigDecimal remaining = paymentAmount;
        BigDecimal principalPaid = BigDecimal.ZERO;
        BigDecimal interestPaid = BigDecimal.ZERO;
        var allocations = new java.util.ArrayList<Allocation>();
        for (int index = start; index < installments.size() && remaining.signum() > 0; index++) {
            InstallmentBalance installment = installments.get(index);
            BigDecimal installmentRemaining = installment.remaining();
            if (installmentRemaining.signum() == 0) continue;
            BigDecimal amount = remaining.min(installmentRemaining);
            BigDecimal interest = amount.min(installment.interestRemaining());
            BigDecimal principal = amount.subtract(interest);
            allocations.add(new Allocation(installment.id(), amount, principal, interest));
            remaining = remaining.subtract(amount);
            principalPaid = principalPaid.add(principal);
            interestPaid = interestPaid.add(interest);
        }
        if (remaining.signum() > 0) {
            throw new IllegalArgumentException("No se pudo distribuir el pago entre las cuotas");
        }
        return new AllocationPlan(List.copyOf(allocations), principalPaid, interestPaid);
    }

    private int findStart(List<InstallmentBalance> installments, UUID selectedInstallmentId) {
        if (selectedInstallmentId != null) {
            for (int index = 0; index < installments.size(); index++) {
                if (selectedInstallmentId.equals(installments.get(index).id())) return index;
            }
            throw new IllegalArgumentException("La cuota seleccionada no pertenece al préstamo");
        }
        for (int index = 0; index < installments.size(); index++) {
            if (!"PAID".equals(installments.get(index).status())) return index;
        }
        return installments.size();
    }

    public record InstallmentBalance(UUID id, BigDecimal amountDue, BigDecimal amountPaid,
                                     BigDecimal interestDue, BigDecimal interestPaid, String status) {
        public BigDecimal remaining() {
            return amountDue.subtract(amountPaid).max(BigDecimal.ZERO);
        }

        public BigDecimal interestRemaining() {
            return interestDue.subtract(interestPaid).max(BigDecimal.ZERO);
        }
    }

    public record Allocation(UUID installmentId, BigDecimal amount, BigDecimal principal, BigDecimal interest) {}

    public record AllocationPlan(List<Allocation> allocations, BigDecimal principalPaid, BigDecimal interestPaid) {}
}
