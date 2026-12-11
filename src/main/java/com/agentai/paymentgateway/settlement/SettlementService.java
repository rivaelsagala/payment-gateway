package com.agentai.paymentgateway.settlement;

import com.agentai.paymentgateway.ledger.application.LedgerService;
import com.agentai.paymentgateway.payment.domain.Payment;
import com.agentai.paymentgateway.payment.domain.PaymentRepository;
import com.agentai.paymentgateway.payment.domain.PaymentStatus;
import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import com.agentai.paymentgateway.shared.money.Money;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Settlement import and reconciliation. The provider file is the source of truth for cash that
 * actually arrived; reconciliation explains every difference instead of hiding it.
 */
@Service
public class SettlementService {

    private static final String HEADER = "type,provider_ref,amount_minor,fee_minor,settled_at";

    private final JdbcClient jdbc;
    private final PaymentRepository payments;
    private final LedgerService ledger;

    public SettlementService(JdbcClient jdbc, PaymentRepository payments, LedgerService ledger) {
        this.jdbc = jdbc;
        this.payments = payments;
        this.ledger = ledger;
    }

    public record Line(String type, String providerRef, long amountMinor, long feeMinor,
                       Instant settledAt) {
    }

    public record ImportResult(String provider, LocalDate settlementDate, int lines, int settled,
                               int recovered, int amountMismatch, int missingInSystem,
                               int duplicateRefs) {
    }

    public record Reconciliation(LocalDate settlementDate, int missingInSettlement,
                                 int missingInSystem, int amountMismatch, int duplicateRefs,
                                 int recovered, List<String> missingInSettlementRefs,
                                 List<String> missingInSystemRefs,
                                 List<String> amountMismatchRefs) {
    }

    /** The simulator's settlement file: captures net of fee, plus refunds as negative rows. */
    public String exportCsv(String provider, LocalDate date) {
        List<Line> rows = jdbc.sql("""
                        select 'CAPTURE' as type, p.provider_ref, p.amount_minor,
                               (p.amount_minor * 7) / 1000 as fee_minor, p.updated_at as settled_at
                        from payment p
                        where p.provider = :provider and p.status in ('PAID', 'SETTLED')
                          and p.updated_at::date = :date
                        union all
                        select 'REFUND', p.provider_ref, -r.amount_minor, 0, r.updated_at
                        from refund r join payment p on p.id = r.payment_id
                        where p.provider = :provider and r.status = 'SUCCEEDED'
                          and r.updated_at::date = :date
                        order by 1, 2
                        """)
                .param("provider", provider)
                .param("date", date)
                .query((rs, rowNum) -> new Line(rs.getString("type"), rs.getString("provider_ref"),
                        rs.getLong("amount_minor"), rs.getLong("fee_minor"),
                        rs.getObject("settled_at", OffsetDateTime.class).toInstant()))
                .list();

        StringBuilder csv = new StringBuilder(HEADER).append('\n');
        for (Line line : rows) {
            csv.append(line.type()).append(',')
                    .append(line.providerRef()).append(',')
                    .append(line.amountMinor()).append(',')
                    .append(line.feeMinor()).append(',')
                    .append(line.settledAt()).append('\n');
        }
        return csv.toString();
    }

    @Transactional
    public ImportResult importCsv(String provider, LocalDate date, String csv) {
        List<Line> lines = parse(csv);
        UUID reportId = UUID.randomUUID();
        try {
            jdbc.sql("insert into settlement_report (id, provider, settlement_date, file_name) " +
                            "values (?, ?, ?, ?)")
                    .params(reportId, provider, date, provider + "-" + date + ".csv")
                    .update();
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(ApiErrorCode.SETTLEMENT_ALREADY_IMPORTED,
                    "settlement for " + date + " was already imported");
        }

        int settled = 0;
        int recovered = 0;
        int mismatch = 0;
        int missingInSystem = 0;
        int duplicates = 0;
        Set<String> seen = new HashSet<>();
        Set<String> captureRefs = new HashSet<>();
        Instant now = Instant.now();

        for (Line line : lines) {
            jdbc.sql("insert into settlement_line (report_id, type, provider_ref, amount_minor, " +
                            "fee_minor, settled_at) values (?, ?, ?, ?, ?, ?)")
                    .params(reportId, line.type(), line.providerRef(), line.amountMinor(),
                            line.feeMinor(),
                            OffsetDateTime.ofInstant(line.settledAt(), ZoneOffset.UTC))
                    .update();

            if (!seen.add(line.type() + ":" + line.providerRef())) {
                duplicates++;
                continue;
            }
            if ("REFUND".equals(line.type())) {
                continue;
            }
            captureRefs.add(line.providerRef());

            var found = payments.findByProviderRef(provider, line.providerRef());
            if (found.isEmpty()) {
                missingInSystem++;
                continue;
            }
            Payment payment = found.get();
            if (payment.amount().amountMinor() != line.amountMinor()) {
                mismatch++;
                continue;
            }
            if (payment.status() == PaymentStatus.SETTLED) {
                continue;
            }
            if (payment.status() == PaymentStatus.PENDING) {
                payment.markPaid(now);
                payment = payments.save(payment);
                ledger.postPaid(payment, now);
                recovered++;
            }
            if (payment.status() != PaymentStatus.PAID) {
                continue;
            }
            payment.markSettled(now);
            Payment settledPayment = payments.save(payment);
            ledger.postSettlement(settledPayment, payment.amount(),
                    Money.of(line.feeMinor(), payment.amount().currency()), line.settledAt());
            settled++;
        }

        List<String> paidRefs = jdbc.sql("select provider_ref from payment " +
                        "where provider = ? and status = 'PAID' and updated_at::date <= ?")
                .params(provider, date).query(String.class).list();
        int missingInSettlement = 0;
        for (String ref : paidRefs) {
            if (!captureRefs.contains(ref)) {
                missingInSettlement++;
            }
        }

        jdbc.sql("insert into reconciliation_run (id, run_date, missing_in_settlement, " +
                        "missing_in_system, amount_mismatch, duplicate_refs, recovered) " +
                        "values (?, ?, ?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), date, missingInSettlement, missingInSystem, mismatch,
                        duplicates, recovered)
                .update();

        return new ImportResult(provider, date, lines.size(), settled, recovered, mismatch,
                missingInSystem, duplicates);
    }

    public Reconciliation reconcile(LocalDate date) {
        String provider = jdbc.sql("select provider from settlement_report where settlement_date = ? " +
                        "order by imported_at desc limit 1")
                .param(date).query(String.class).optional().orElse("simulator");

        List<Line> lines = jdbc.sql("select type, provider_ref, amount_minor, fee_minor, settled_at " +
                        "from settlement_line l join settlement_report r on r.id = l.report_id " +
                        "where r.settlement_date = ? order by l.id")
                .param(date)
                .query((rs, rowNum) -> new Line(rs.getString("type"), rs.getString("provider_ref"),
                        rs.getLong("amount_minor"), rs.getLong("fee_minor"),
                        rs.getObject("settled_at", OffsetDateTime.class).toInstant()))
                .list();

        Set<String> captureRefs = new HashSet<>();
        Set<String> seen = new HashSet<>();
        List<String> missingInSystemRefs = new ArrayList<>();
        List<String> amountMismatchRefs = new ArrayList<>();
        int duplicates = 0;

        for (Line line : lines) {
            if (!seen.add(line.type() + ":" + line.providerRef())) {
                duplicates++;
                continue;
            }
            if (!"CAPTURE".equals(line.type())) {
                continue;
            }
            captureRefs.add(line.providerRef());
            var found = payments.findByProviderRef(provider, line.providerRef());
            if (found.isEmpty()) {
                missingInSystemRefs.add(line.providerRef());
            } else if (found.get().amount().amountMinor() != line.amountMinor()) {
                amountMismatchRefs.add(line.providerRef());
            }
        }

        List<String> paidRefs = jdbc.sql("select provider_ref from payment " +
                        "where provider = ? and status = 'PAID' and updated_at::date <= ?")
                .params(provider, date).query(String.class).list();
        List<String> missingInSettlementRefs = paidRefs.stream()
                .filter(ref -> !captureRefs.contains(ref)).toList();

        Integer recovered = jdbc.sql("select coalesce(sum(recovered),0) from reconciliation_run " +
                        "where run_date = ?")
                .param(date).query(Integer.class).single();

        return new Reconciliation(date, missingInSettlementRefs.size(), missingInSystemRefs.size(),
                amountMismatchRefs.size(), duplicates, recovered == null ? 0 : recovered,
                missingInSettlementRefs, missingInSystemRefs, amountMismatchRefs);
    }

    private List<Line> parse(String csv) {
        String[] rawLines = csv.split("\\R");
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < rawLines.length; i++) {
            String row = rawLines[i].trim();
            if (row.isEmpty()) {
                continue;
            }
            if (i == 0 && row.startsWith("type,")) {
                continue;
            }
            String[] parts = row.split(",");
            if (parts.length != 5) {
                throw new ApiException(ApiErrorCode.VALIDATION_FAILED,
                        "settlement row " + (i + 1) + " must have 5 columns");
            }
            try {
                lines.add(new Line(parts[0].trim(), parts[1].trim(),
                        Long.parseLong(parts[2].trim()), Long.parseLong(parts[3].trim()),
                        Instant.parse(parts[4].trim())));
            } catch (RuntimeException e) {
                throw new ApiException(ApiErrorCode.VALIDATION_FAILED,
                        "settlement row " + (i + 1) + " is malformed: " + e.getMessage());
            }
        }
        return lines;
    }
}
