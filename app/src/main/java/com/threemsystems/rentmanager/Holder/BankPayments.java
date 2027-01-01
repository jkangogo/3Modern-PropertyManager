package com.threemsystems.rentmanager.Holder;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.AdapterView;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.android.volley.toolbox.StringRequest;
import com.threemsystems.rentmanager.ApiClient;
import com.threemsystems.rentmanager.Config;
import com.threemsystems.rentmanager.FormRequest;
import com.threemsystems.rentmanager.R;
import com.threemsystems.rentmanager.ReportColumn;
import com.threemsystems.rentmanager.ReportSupport;
import com.threemsystems.rentmanager.ReportTableHost;
import com.threemsystems.rentmanager.ScreenNav;
import com.threemsystems.rentmanager.SessionManager;
import com.threemsystems.rentmanager.UiNotifier;
import com.threemsystems.rentmanager.VolleyErrors;
import com.threemsystems.rentmanager.spinnerItems;

import org.json.JSONArray;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Money moving through the banks (Equity/Jenga and KCB Buni), mirroring the web app's
 * "Bank payments (Automated)" panel.
 *
 * The first three lists match the web Payments page. "Inbound" is what the banks reported
 * (Equity and KCB, plus M-Pesa prompts we sent). "Payment links" are requests waiting for the tenant to pay.
 * "Outbound" is money leaving the landlord's Equity or KCB account. "Awaiting assignment" holds
 * successful payments whose tenant could not be worked out; tap a row to post it.
 * "Auto-posted" shows what has already been credited. Creating a link or a transfer
 * asks for the password again because these move money.
 */
public class BankPayments extends AppCompatActivity {
    private static final String VIEW_INBOUND = "Inbound (all banks)";
    private static final String VIEW_UNMATCHED = "Awaiting assignment";
    private static final String VIEW_POSTED = "Auto-posted";
    private static final String VIEW_LINKS = "Payment links (Equity)";
    private static final String VIEW_TRANSFERS = "Outbound (all banks)";
    private static final String ACTION_REFRESH = "Refresh";
    private static final String ACTION_DISMISS = "Dismiss selected";
    private static final String ACTION_LINK = "Send payment link";
    private static final String ACTION_TRANSFER = "New transfer";

    private static final String BANK_EQUITY = "EQUITY";
    private static final String BANK_KCB = "KCB";

    private static final String CH_WALLET = "mobile_wallet";
    private static final String CH_WITHIN_EQUITY = "within_equity";
    private static final String CH_KCB_INTERNAL = "kcb_internal";
    private static final String CH_EFT = "eft";
    private static final String CH_PESALINK_MOBILE = "pesalink_mobile";
    private static final String CH_PESALINK_ACCOUNT = "pesalink_account";
    private static final String CH_RTGS = "rtgs";

    private final Config conf = Config.getInstance();
    private final ArrayList<HashMap<String, String>> rowsShown = new ArrayList<>();
    private Spinner spnView, spnAction;
    private TextView hint;
    private ReportTableHost table;
    private String ownerId, username;
    private String view = VIEW_INBOUND;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_bank_payments);
        ScreenNav.bind(this);

        SessionManager session = SessionManager.get(this);
        ownerId = session.getOwnerId();
        username = session.getUsername();

        spnView = findViewById(R.id.spnview);
        spnAction = findViewById(R.id.spnact);
        hint = findViewById(R.id.tvBankHint);
        table = ReportTableHost.attach(this);
        table.setListener((position, row) -> {
            if (VIEW_UNMATCHED.equals(view) && !ReportSupport.isFooterRow(row)) {
                showAssignDialog(row);
            }
        });

        ReportSupport.bindChoices(spnView, VIEW_INBOUND, VIEW_LINKS, VIEW_TRANSFERS, VIEW_UNMATCHED, VIEW_POSTED);
        spnView.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                Object item = parent.getItemAtPosition(position);
                view = item == null ? VIEW_UNMATCHED : item.toString();
                applyColumns();
                load();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        ReportSupport.bindActionSpinner(spnAction,
                Arrays.asList(ACTION_REFRESH, ACTION_LINK, ACTION_TRANSFER, ACTION_DISMISS),
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                        handleAction(ReportSupport.selectedAction(parent));
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {
                    }
                });
        applyColumns();
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void applyColumns() {
        if (VIEW_INBOUND.equals(view)) {
            table.setEmpty("No inbound payments yet.");
            table.setColumns(
                    ReportColumn.center("#", "#", 48),
                    ReportColumn.of("date", "Received", 120),
                    ReportColumn.of("event", "Event", 120),
                    ReportColumn.of("source", "Source", 90),
                    ReportColumn.of("ref", "Bank Ref", 140),
                    ReportColumn.of("txn", "Txn Ref", 150),
                    ReportColumn.of("bill", "Bill #", 140),
                    ReportColumn.of("mode", "Mode", 90),
                    ReportColumn.money("amount", "Amount", 110),
                    ReportColumn.of("status", "Status", 100),
                    ReportColumn.of("posted", "Posted", 110)
            );
            hint.setText("What the banks reported (Equity and KCB), plus M-Pesa prompts sent from here. "
                    + "Source is the bank; Event is how it arrived. Rows marked UAT are bank tests and are never posted.");
        } else if (VIEW_UNMATCHED.equals(view)) {
            table.setEmpty("Nothing is waiting. Every bank payment has been posted.");
            table.setColumns(
                    ReportColumn.center("#", "#", 48),
                    ReportColumn.of("date", "Received", 110),
                    ReportColumn.of("ref", "Bank Ref", 130),
                    ReportColumn.of("payer", "Paid By", 150),
                    ReportColumn.of("phone", "Payer Phone", 120),
                    ReportColumn.of("account", "Account Typed", 130),
                    ReportColumn.money("amount", "Amount", 110),
                    ReportColumn.of("reason", "Why Unmatched", 260)
            );
            hint.setText("Payments received through the bank (Equity or KCB) are posted to tenants automatically. "
                    + "Anything that could not be matched waits here; tap a row to assign it.");
        } else if (VIEW_LINKS.equals(view)) {
            table.setEmpty("No payment links sent yet. Use Action > Send payment link.");
            table.setColumns(
                    ReportColumn.center("#", "#", 48),
                    ReportColumn.of("date", "Sent", 110),
                    ReportColumn.of("ref", "Link Ref", 150),
                    ReportColumn.of("bank", "Bank Ref", 140),
                    ReportColumn.of("customer", "Sent To", 150),
                    ReportColumn.of("phone", "Phone", 120),
                    ReportColumn.money("amount", "Amount", 110),
                    ReportColumn.of("status", "Status", 100),
                    ReportColumn.of("posted", "Posted", 110)
            );
            hint.setText("A request for money, not money received. Equity creates the link straight away. "
                    + "The SMS often does not arrive, so the tenant pays by opening the link. "
                    + "When they pay, the status becomes Completed and the rent is posted.");
        } else if (VIEW_TRANSFERS.equals(view)) {
            table.setEmpty("No transfers made yet. Use Action > New transfer.");
            table.setColumns(
                    ReportColumn.center("#", "#", 48),
                    ReportColumn.of("date", "Sent", 110),
                    ReportColumn.of("bankname", "Bank", 80),
                    ReportColumn.of("channel", "Via", 150),
                    ReportColumn.of("ref", "Reference", 150),
                    ReportColumn.of("bank", "Bank Ref", 140),
                    ReportColumn.of("to", "Recipient", 150),
                    ReportColumn.of("dest", "Number / Account", 130),
                    ReportColumn.money("amount", "Amount", 110),
                    ReportColumn.of("status", "Status", 100)
            );
            hint.setText("Money leaving the landlord's Equity or KCB account. Pending means it was sent and the bank has not confirmed yet; refresh after a minute. "
                    + "Completed means the bank confirmed it. Failed means the bank rejected it, or never accepted the reference.");
        } else {
            table.setEmpty("No bank payments have been posted yet.");
            table.setColumns(
                    ReportColumn.center("#", "#", 48),
                    ReportColumn.of("date", "Date", 100),
                    ReportColumn.of("ref", "Bank Ref", 130),
                    ReportColumn.of("tenant", "Tenant", 150),
                    ReportColumn.of("property", "Property", 130),
                    ReportColumn.of("unit", "Unit", 90),
                    ReportColumn.money("amount", "Amount", 110),
                    ReportColumn.of("payer", "Paid By", 150),
                    ReportColumn.of("matched", "Matched By", 110),
                    ReportColumn.of("mode", "Pay Mode", 90)
            );
            hint.setText("Bank payments already credited to tenants, with how each one was matched "
                    + "(reference, payer phone, remembered payer, or assigned by hand).");
        }
    }

    private void load() {
        if (!ReportSupport.filled(ownerId)) {
            return;
        }
        String kind = kindFor(view);
        Map<String, String> params = new HashMap<>();
        params.put("kind", kind);
        params.put("owner", ownerId);
        params.put("limit", "200");
        String url = ReportSupport.withQuery(conf.getEQUITYURL() + "list.php", params);
        StringRequest request = new FormRequest(url,
                response -> bind(kind, response),
                error -> VolleyErrors.show(BankPayments.this, error));
        ReportSupport.enqueue(this, request);
    }

    private static String kindFor(String view) {
        if (VIEW_INBOUND.equals(view)) {
            return "events";
        }
        if (VIEW_POSTED.equals(view)) {
            return "posted";
        }
        if (VIEW_LINKS.equals(view)) {
            return "links";
        }
        if (VIEW_TRANSFERS.equals(view)) {
            return "transactions";
        }
        return "unmatched";
    }

    private void bind(String kind, String response) {
        rowsShown.clear();
        JSONArray rows = new JSONArray();
        try {
            JSONObject json = new JSONObject(response);
            if (!json.optBoolean("ok", false)) {
                UiNotifier.snack(this, json.optString("error", "Couldn't load bank payments."));
            }
            // list.php names the array after the kind: payments / links / transactions.
            JSONArray found = json.optJSONArray(kind);
            if (found == null) {
                found = json.optJSONArray("payments");
            }
            if (found != null) {
                rows = found;
            }
        } catch (Exception e) {
            UiNotifier.snack(this, "Couldn't read bank payments. Try again.");
        }

        BigDecimal total = BigDecimal.ZERO;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject json = rows.optJSONObject(i);
            if (json == null) {
                continue;
            }
            total = total.add(ReportSupport.moneyAmount(json.optString("amount")));
            HashMap<String, String> item = new HashMap<>();
            item.put("#", String.valueOf(i + 1));
            item.put("event_id", json.optString("id"));
            item.put("amount", ReportSupport.money(json.optString("amount")));
            item.put("amount_raw", json.optString("amount"));
            if ("events".equals(kind)) {
                item.put("date", shortDate(json.optString("received_at")));
                item.put("event", ReportSupport.displayOrDash(
                        ReportSupport.opt(json, "event_label", "event_type")));
                item.put("source", sourceLabel(json.optString("source")));
                item.put("ref", bankRef(json));
                item.put("txn", ReportSupport.displayOrDash(json.optString("transaction_reference")));
                item.put("bill", ReportSupport.displayOrDash(json.optString("bill_number")));
                item.put("mode", ReportSupport.displayOrDash(json.optString("payment_mode")));
                item.put("status", statusLabel(json.optString("status")));
                item.put("posted", postedLabel(json));
                rowsShown.add(item);
                continue;
            }
            if ("links".equals(kind)) {
                item.put("date", shortDate(json.optString("created_at")));
                item.put("ref", ReportSupport.displayOrDash(json.optString("reference")));
                item.put("bank", ReportSupport.displayOrDash(json.optString("external_reference")));
                item.put("customer", ReportSupport.displayOrDash(json.optString("customer_name")));
                item.put("phone", ReportSupport.displayOrDash(json.optString("customer_phone")));
                item.put("status", statusLabel(json.optString("status")));
                item.put("posted", postedLabel(json));
                rowsShown.add(item);
                continue;
            }
            if ("transactions".equals(kind)) {
                item.put("date", shortDate(json.optString("created_at")));
                item.put("bankname", sourceLabel(json.optString("bank", BANK_EQUITY)));
                item.put("channel", channelLabel(json.optString("txn_type")));
                item.put("ref", ReportSupport.displayOrDash(json.optString("reference")));
                item.put("bank", ReportSupport.displayOrDash(json.optString("external_reference")));
                item.put("to", ReportSupport.displayOrDash(json.optString("destination_name")));
                item.put("dest", ReportSupport.displayOrDash(
                        ReportSupport.opt(json, "destination_mobile", "destination_account")));
                item.put("status", statusLabel(json.optString("status")));
                rowsShown.add(item);
                continue;
            }
            item.put("ref", bankRef(json));
            item.put("payer", ReportSupport.displayOrDash(json.optString("payer_name")));
            item.put("phone", ReportSupport.displayOrDash(json.optString("payer_phone")));
            if ("unmatched".equals(kind)) {
                item.put("date", shortDate(json.optString("received_at")));
                item.put("account", ReportSupport.displayOrDash(
                        ReportSupport.opt(json, "bill_number", "customer_reference")));
                item.put("reason", ReportSupport.displayOrDash(json.optString("match_note")));
            } else {
                item.put("date", json.optString("payment_date"));
                item.put("tenant", json.optString("tenant_name"));
                item.put("property", ReportSupport.displayOrDash(json.optString("property_name")));
                item.put("unit", ReportSupport.displayOrDash(ReportSupport.opt(json, "unit_name", "unit_code")));
                item.put("matched", matchedLabel(json.optString("matched_by")));
                item.put("mode", ReportSupport.displayOrDash(json.optString("payment_mode")));
            }
            rowsShown.add(item);
        }
        if (!rowsShown.isEmpty()) {
            HashMap<String, String> totalRow = new HashMap<>();
            for (String key : Arrays.asList("#", "date", "ref", "bank", "payer", "phone", "account", "reason",
                    "tenant", "property", "unit", "matched", "mode", "customer", "status", "channel", "to", "dest",
                    "event", "source", "txn", "bill", "posted", "bankname")) {
                totalRow.put(key, "");
            }
            String totalKey = "events".equals(kind) ? "event"
                    : "unmatched".equals(kind) ? "payer"
                    : "links".equals(kind) ? "customer"
                    : "transactions".equals(kind) ? "to" : "tenant";
            totalRow.put(totalKey, "TOTAL");
            totalRow.put("amount", ReportSupport.money(total));
            ReportSupport.markFooter(totalRow);
            rowsShown.add(totalRow);
        }
        table.setRows(rowsShown);
    }

    private static String shortDate(String dateTime) {
        if (dateTime == null) {
            return "";
        }
        return dateTime.length() >= 16 ? dateTime.substring(0, 16) : dateTime;
    }

    private static String matchedLabel(String matchedBy) {
        if (matchedBy == null) {
            return "-";
        }
        switch (matchedBy) {
            case "reference":
                return "Reference";
            case "phone":
                return "Payer phone";
            case "payer_map":
                return "Known payer";
            case "link":
                return "Payment link";
            case "manual":
                return "Assigned";
            default:
                return ReportSupport.displayOrDash(matchedBy);
        }
    }

    private static String bankRef(JSONObject json) {
        String bank = json.optString("bank_reference").trim();
        if (bank.isEmpty() || "NONE".equalsIgnoreCase(bank) || "NULL".equalsIgnoreCase(bank)) {
            bank = json.optString("transaction_reference");
        }
        return ReportSupport.displayOrDash(bank);
    }

    private static String postedLabel(JSONObject json) {
        String id = json.optString("tenant_payment_id").trim();
        if (!id.isEmpty() && !"0".equals(id) && !"null".equalsIgnoreCase(id)) {
            return "Posted #" + id;
        }
        return "Not posted";
    }

    private static String sourceLabel(String source) {
        if ("SIMULATOR".equalsIgnoreCase(source)) {
            return "Simulator";
        }
        if (BANK_EQUITY.equalsIgnoreCase(source)) {
            return "Equity";
        }
        if (BANK_KCB.equalsIgnoreCase(source)) {
            return "KCB";
        }
        return ReportSupport.displayOrDash(source);
    }

    private static String statusLabel(String status) {
        if (status == null || status.isEmpty()) {
            return "-";
        }
        switch (status.toUpperCase(java.util.Locale.ROOT)) {
            case "PENDING":
                return "Pending";
            case "ACCEPTED":
                return "Accepted";
            case "COMPLETED":
            case "PAID":
                return "Completed";
            case "SUCCESS":
                return "Success";
            case "FAILED":
                return "Failed";
            default:
                return status;
        }
    }

    private static String channelLabel(String channel) {
        if (channel == null) {
            return "-";
        }
        switch (channel) {
            case CH_WALLET:
                return "M-Pesa wallet";
            case CH_WITHIN_EQUITY:
                return "Equity account";
            case CH_PESALINK_MOBILE:
                return "Pesalink (phone)";
            case CH_PESALINK_ACCOUNT:
                return "Pesalink (bank)";
            case CH_RTGS:
                return "RTGS / EFT";
            default:
                return ReportSupport.displayOrDash(channel);
        }
    }

    private void handleAction(String action) {
        if (ACTION_REFRESH.equals(action)) {
            load();
        } else if (ACTION_LINK.equals(action)) {
            showPaymentLinkDialog();
        } else if (ACTION_TRANSFER.equals(action)) {
            showTransferDialog();
        } else if (ACTION_DISMISS.equals(action)) {
            HashMap<String, String> row = table.selectedRow();
            if (!VIEW_UNMATCHED.equals(view) || row == null || !ReportSupport.filled(row.get("event_id"))) {
                UiNotifier.snack(this, "Tap a waiting payment first.");
                return;
            }
            confirmDismiss(row);
        }
    }

    private void confirmDismiss(HashMap<String, String> row) {
        new AlertDialog.Builder(this)
                .setTitle("Dismiss payment?")
                .setMessage("KSh " + row.get("amount") + " from " + row.get("payer")
                        + " will be hidden from this list. It stays in the bank log and can still be assigned later.")
                .setPositiveButton("Dismiss", (d, w) -> {
                    String[] fields = {"action", "event_id", "user", "reason"};
                    String[] data = {"dismiss", row.get("event_id"), username, "dismissed from mobile"};
                    ApiClient.get().postOnce(this, conf.getEQUITYURL() + "assign.php", fields, data, new ApiClient.Callback() {
                        @Override
                        public void onSuccess(String result) {
                            UiNotifier.snack(BankPayments.this, UiNotifier.jsonSuccess(result)
                                    ? "Payment dismissed." : UiNotifier.userMessage(result, "Couldn't dismiss that payment."));
                            load();
                        }

                        @Override
                        public void onError(String message) {
                            UiNotifier.snack(BankPayments.this, message);
                        }
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showAssignDialog(HashMap<String, String> row) {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_assign_bank_payment, null, false);
        TextView summary = content.findViewById(R.id.tvAssignSummary);
        TextView reason = content.findViewById(R.id.tvAssignReason);
        Spinner spnProperty = content.findViewById(R.id.spnAssignProperty);
        Spinner spnUnit = content.findViewById(R.id.spnAssignUnit);
        Spinner spnTenant = content.findViewById(R.id.spnAssignTenant);
        CheckBox remember = content.findViewById(R.id.chkRememberPayer);

        summary.setText("KSh " + row.get("amount") + " paid by " + row.get("payer")
                + " (" + row.get("phone") + ")\nBank ref " + row.get("ref")
                + " · account typed: " + row.get("account"));
        reason.setText(row.get("reason"));
        boolean hasPhone = ReportSupport.filled(row.get("phone")) && !"-".equals(row.get("phone"));
        remember.setEnabled(hasPhone);
        remember.setChecked(false);

        List<spinnerItems> properties = new ArrayList<>();
        List<spinnerItems> units = new ArrayList<>();
        List<spinnerItems> tenants = new ArrayList<>();
        ReportSupport.loadOwnerProperties(this, spnProperty, properties);
        ReportSupport.loadUnits(this, "", spnUnit, units);
        ReportSupport.loadTenantsForUnit(this, "", spnTenant, tenants);
        ReportSupport.onItem(spnProperty, item -> ReportSupport.loadUnits(this, item.getId(), spnUnit, units));
        ReportSupport.onItem(spnUnit, item -> ReportSupport.loadTenantsForUnit(this, item.getId(), spnTenant, tenants));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Assign bank payment")
                .setView(content)
                .setPositiveButton("Post to tenant", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String tenantId = ReportSupport.spinnerId(spnTenant);
            if (!ReportSupport.filled(tenantId)) {
                UiNotifier.snack(this, "Choose the tenant to credit.");
                return;
            }
            String tenantName = ReportSupport.spinnerName(spnTenant);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            String[] fields = {"action", "event_id", "tenant_identifier", "owner_identifier", "remember_payer", "user"};
            String[] data = {"assign", row.get("event_id"), tenantId, ownerId, remember.isChecked() ? "1" : "0", username};
            ApiClient.get().postOnce(this, conf.getEQUITYURL() + "assign.php", fields, data, new ApiClient.Callback() {
                @Override
                public void onSuccess(String result) {
                    if (UiNotifier.jsonSuccess(result)) {
                        dialog.dismiss();
                        UiNotifier.snack(BankPayments.this, "KSh " + row.get("amount") + " posted to " + tenantName + ".");
                        load();
                    } else {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                        UiNotifier.snack(BankPayments.this, UiNotifier.userMessage(result, "Couldn't post that payment."));
                    }
                }

                @Override
                public void onError(String message) {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    UiNotifier.snack(BankPayments.this, message);
                }
            });
        }));
        dialog.show();
    }

    /* ---- payment link (inbound collection) --------------------------------- */

    private void showPaymentLinkDialog() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_payment_link, null, false);
        Spinner spnProperty = content.findViewById(R.id.spnLinkProperty);
        Spinner spnUnit = content.findViewById(R.id.spnLinkUnit);
        Spinner spnTenant = content.findViewById(R.id.spnLinkTenant);
        EditText etAmount = content.findViewById(R.id.etLinkAmount);
        EditText etPhone = content.findViewById(R.id.etLinkPhone);
        EditText etName = content.findViewById(R.id.etLinkName);
        EditText etPassword = content.findViewById(R.id.etLinkPassword);
        ReportSupport.bindMoney(etAmount);
        etName.setText("Rent payment");

        List<spinnerItems> properties = new ArrayList<>();
        List<spinnerItems> units = new ArrayList<>();
        List<spinnerItems> tenants = new ArrayList<>();
        // tenant_identifier -> phone on file, so the SMS goes to the tenant by default.
        Map<String, String> tenantPhones = new HashMap<>();
        ReportSupport.loadOwnerProperties(this, spnProperty, properties);
        ReportSupport.loadUnits(this, "", spnUnit, units);
        ReportSupport.loadTenantsForUnit(this, "", spnTenant, tenants);
        ReportSupport.onItem(spnProperty, item -> ReportSupport.loadUnits(this, item.getId(), spnUnit, units));
        ReportSupport.onItem(spnUnit, item -> {
            tenantPhones.clear();
            if (!ReportSupport.filled(item.getId())) {
                ReportSupport.loadTenantsForUnit(this, "", spnTenant, tenants);
                return;
            }
            ReportSupport.loadRows(this, conf.getSERVERURL() + "list_tenantidname.php", "unit_code", item.getId(), rows -> {
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject json = rows.optJSONObject(i);
                    if (json != null) {
                        tenantPhones.put(json.optString("tenant_identifier"), json.optString("tenant_tel"));
                    }
                }
                ReportSupport.fillNamed(spnTenant, tenants, rows, "tenant_identifier", "tenant_name", "Select tenant");
            });
        });
        ReportSupport.onItem(spnTenant, item -> {
            String phone = tenantPhones.get(item.getId());
            if (ReportSupport.filled(phone)) {
                etPhone.setText(phone);
            }
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Send payment link")
                .setView(content)
                .setPositiveButton("Create link", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String tenantId = ReportSupport.spinnerId(spnTenant);
            String tenantName = ReportSupport.spinnerName(spnTenant);
            String amount = ReportSupport.moneyInput(etAmount);
            String phone = ReportSupport.text(etPhone);
            String password = ReportSupport.text(etPassword);
            if (!ReportSupport.filled(tenantId)) {
                UiNotifier.snack(this, "Choose the tenant to bill.");
                return;
            }
            if (!ReportSupport.filled(amount) || ReportSupport.moneyValue(amount) <= 0) {
                UiNotifier.snack(this, "Enter the amount to request.");
                return;
            }
            if (!ReportSupport.filled(phone)) {
                UiNotifier.snack(this, "Enter the phone number to send the link to.");
                return;
            }
            if (!ReportSupport.filled(password)) {
                UiNotifier.snack(this, "Enter your password to authorise.");
                return;
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            String[] fields = {"username", "password", "amount", "customer_name", "customer_phone",
                    "name", "tenant_identifier", "notifications"};
            String[] data = {username, password, amount, tenantName, phone,
                    ReportSupport.text(etName), tenantId, "SMS"};
            ApiClient.get().postOnce(this, conf.getEQUITYURL() + "paylink.php", fields, data, new ApiClient.Callback() {
                @Override
                public void onSuccess(String result) {
                    if (UiNotifier.jsonSuccess(result)) {
                        dialog.dismiss();
                        UiNotifier.snack(BankPayments.this, UiNotifier.userMessage(result, "Payment link created. It stays pending until the tenant pays."));
                        switchView(VIEW_LINKS);
                    } else {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                        UiNotifier.snack(BankPayments.this, UiNotifier.userMessage(result, "Couldn't send the payment link."));
                    }
                }

                @Override
                public void onError(String message) {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    UiNotifier.snack(BankPayments.this, message);
                }
            });
        }));
        dialog.show();
    }

    /* ---- outbound transfer (Equity or KCB, as on the web) ---------------------- */

    /** Recipient banks, KCB bank codes (same list as the web form). */
    private static final String[][] BANKS = {
            {"01", "KCB Bank"}, {"68", "Equity Bank"}, {"11", "Co-operative Bank"},
            {"03", "Absa Bank Kenya"}, {"07", "NCBA Bank"}, {"02", "Standard Chartered"},
            {"31", "Stanbic Bank"}, {"63", "Diamond Trust Bank"}, {"57", "I&M Bank"},
            {"70", "Family Bank"}, {"12", "National Bank"}, {"other", "Other (enter bank code)"}};

    private static List<spinnerItems> channelsFor(String bank) {
        if (BANK_KCB.equals(bank)) {
            return Arrays.asList(
                    new spinnerItems(CH_KCB_INTERNAL, "To a KCB account"),
                    new spinnerItems(CH_EFT, "To another bank (EFT)"),
                    new spinnerItems(CH_RTGS, "To another bank (RTGS, large amounts)"));
        }
        return Arrays.asList(
                new spinnerItems(CH_WALLET, "M-Pesa wallet"),
                new spinnerItems(CH_WITHIN_EQUITY, "To an Equity account (within Equity)"),
                new spinnerItems(CH_PESALINK_ACCOUNT, "To another bank – PesaLink (instant)"),
                new spinnerItems(CH_PESALINK_MOBILE, "To a phone linked to a bank – PesaLink"),
                new spinnerItems(CH_RTGS, "To another bank – RTGS (weekdays 9am–3pm)"));
    }

    private static boolean toPhone(String channel) {
        return CH_WALLET.equals(channel) || CH_PESALINK_MOBILE.equals(channel);
    }

    /** Channels where the recipient's bank must be chosen. */
    private static boolean needsBank(String bank, String channel) {
        if (BANK_KCB.equals(bank)) {
            return !CH_KCB_INTERNAL.equals(channel);
        }
        return CH_PESALINK_ACCOUNT.equals(channel) || CH_PESALINK_MOBILE.equals(channel) || CH_RTGS.equals(channel);
    }

    private static int spinnerIndex(Spinner spinner, String id) {
        for (int i = 0; i < spinner.getCount(); i++) {
            Object item = spinner.getItemAtPosition(i);
            if (item instanceof spinnerItems && id.equals(((spinnerItems) item).getId())) {
                return i;
            }
        }
        return -1;
    }

    private void showTransferDialog() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_equity_transfer, null, false);
        Spinner spnBank = content.findViewById(R.id.spnTransferBank);
        TextView tvHint = content.findViewById(R.id.tvTransferHint);
        TextView tvNotice = content.findViewById(R.id.tvTransferNotice);
        View rowPurpose = content.findViewById(R.id.rowTransferPurpose);
        Spinner spnPurpose = content.findViewById(R.id.spnTransferPurpose);
        Spinner spnTenant = content.findViewById(R.id.spnTransferTenant);
        TextView tvSavedLabel = content.findViewById(R.id.tvTransferSavedLabel);
        Spinner spnSaved = content.findViewById(R.id.spnTransferSaved);
        Spinner spnChannel = content.findViewById(R.id.spnTransferChannel);
        View tilMobile = content.findViewById(R.id.tilTransferMobile);
        View tilAccount = content.findViewById(R.id.tilTransferAccount);
        View rowBankPick = content.findViewById(R.id.rowTransferBankPick);
        Spinner spnBankPick = content.findViewById(R.id.spnTransferBankPick);
        View tilBank = content.findViewById(R.id.tilTransferBank);
        EditText etAmount = content.findViewById(R.id.etTransferAmount);
        EditText etName = content.findViewById(R.id.etTransferName);
        EditText etMobile = content.findViewById(R.id.etTransferMobile);
        EditText etAccount = content.findViewById(R.id.etTransferAccount);
        EditText etBank = content.findViewById(R.id.etTransferBank);
        EditText etDescription = content.findViewById(R.id.etTransferDescription);
        EditText etPassword = content.findViewById(R.id.etTransferPassword);
        ReportSupport.bindMoney(etAmount);

        // State shared by the listeners below.
        final String[] bank = {BANK_EQUITY};
        final boolean[] kcbOutbound = {false};
        final JSONArray[] destinations = {new JSONArray()};

        spnBank.setAdapter(ReportSupport.spinnerAdapter(this, Arrays.asList(
                new spinnerItems(BANK_EQUITY, "Equity Bank"), new spinnerItems(BANK_KCB, "KCB Bank"))));
        spnPurpose.setAdapter(ReportSupport.spinnerAdapter(this, Arrays.asList(
                new spinnerItems("tenant_refund", "Tenant refund (overpayment)"),
                new spinnerItems("deposit_refund", "Deposit refund"),
                new spinnerItems("owner_payout", "Owner payout"),
                new spinnerItems("supplier", "Supplier / service"),
                new spinnerItems("other", "Other"))));
        List<spinnerItems> bankItems = new ArrayList<>();
        bankItems.add(new spinnerItems("", "Choose the bank"));
        for (String[] b : BANKS) {
            bankItems.add(new spinnerItems(b[0], "other".equals(b[0]) ? b[1] : b[1] + " (" + b[0] + ")"));
        }
        spnBankPick.setAdapter(ReportSupport.spinnerAdapter(this, bankItems));

        Runnable fillSaved = () -> {
            String channel = ReportSupport.spinnerId(spnChannel);
            String kind = toPhone(channel) ? "mobile" : "account";
            tvSavedLabel.setText("mobile".equals(kind) ? "Saved phone numbers" : "Saved bank accounts");
            List<spinnerItems> saved = new ArrayList<>();
            boolean tenantChosen = ReportSupport.filled(ReportSupport.spinnerId(spnTenant));
            for (int i = 0; i < destinations[0].length(); i++) {
                JSONObject d = destinations[0].optJSONObject(i);
                if (d == null || !kind.equals(d.optString("kind"))) {
                    continue;
                }
                String code = d.optString("bank_code");
                String label = d.optString("display", d.optString("value"))
                        + ("account".equals(kind) && ReportSupport.filled(code) ? " (bank " + code + ")" : "")
                        + (ReportSupport.filled(d.optString("note")) ? " — " + d.optString("note") : "");
                saved.add(new spinnerItems(String.valueOf(i), label));
            }
            saved.add(0, new spinnerItems("", !tenantChosen ? "Choose a tenant first"
                    : saved.isEmpty() ? "None saved — type it below" : "Choose one, or type below"));
            spnSaved.setAdapter(ReportSupport.spinnerAdapter(this, saved));
            spnSaved.setEnabled(saved.size() > 1);
        };

        Runnable applyChannel = () -> {
            String channel = ReportSupport.spinnerId(spnChannel);
            boolean phone = toPhone(channel);
            boolean kcb = BANK_KCB.equals(bank[0]);
            tilMobile.setVisibility(phone ? View.VISIBLE : View.GONE);
            tilAccount.setVisibility(phone ? View.GONE : View.VISIBLE);
            ((com.google.android.material.textfield.TextInputLayout) tilAccount).setHint(
                    kcb && CH_KCB_INTERNAL.equals(channel) ? "KCB account number (max 10)" : "Recipient account number");
            boolean pick = needsBank(bank[0], channel);
            rowBankPick.setVisibility(pick ? View.VISIBLE : View.GONE);
            tilBank.setVisibility(pick && "other".equals(ReportSupport.spinnerId(spnBankPick)) ? View.VISIBLE : View.GONE);
            fillSaved.run();
        };

        Runnable applyBank = () -> {
            boolean kcb = BANK_KCB.equals(bank[0]);
            tvHint.setText(kcb
                    ? "Pay out of the landlord's KCB account (refunds, payouts, suppliers) through KCB Buni. "
                    + "You re-enter your password to authorise it."
                    : "Send money through the Equity API. It stays pending until the bank confirms it. "
                    + "PesaLink needs at least KSh 100. You re-enter your password to authorise it.");
            tvNotice.setText("KCB transfers are not switched on for this account yet. KCB will not be called "
                    + "until KCB Buni outbound is enabled.");
            tvNotice.setVisibility(kcb && !kcbOutbound[0] ? View.VISIBLE : View.GONE);
            rowPurpose.setVisibility(kcb ? View.VISIBLE : View.GONE);
            spnChannel.setAdapter(ReportSupport.spinnerAdapter(this, channelsFor(bank[0])));
            applyChannel.run();
        };

        ReportSupport.onItem(spnBank, item -> {
            bank[0] = item.getId();
            applyBank.run();
        });
        ReportSupport.onItem(spnChannel, item -> applyChannel.run());
        ReportSupport.onItem(spnBankPick, item -> tilBank.setVisibility(
                "other".equals(item.getId()) && rowBankPick.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE));

        // Tenants this landlord can pay out to (moved-out tenants included, for deposits).
        Map<String, String> tenantNames = new HashMap<>();
        Map<String, String> q = new HashMap<>();
        q.put("ownerid", ownerId);
        ReportSupport.enqueue(this, new FormRequest(ReportSupport.withQuery(conf.getEQUITYURL() + "payees.php", q),
                response -> {
                    List<spinnerItems> items = new ArrayList<>();
                    try {
                        JSONArray ts = new JSONObject(response).optJSONArray("tenants");
                        java.util.Set<String> props = new java.util.HashSet<>();
                        for (int i = 0; ts != null && i < ts.length(); i++) {
                            props.add(ts.getJSONObject(i).optString("property_name"));
                        }
                        for (int i = 0; ts != null && i < ts.length(); i++) {
                            JSONObject t = ts.getJSONObject(i);
                            String unit = ReportSupport.displayOrDash(t.optString("unit_name"));
                            String label = (props.size() > 1 && ReportSupport.filled(t.optString("property_name"))
                                    ? t.optString("property_name") + " / " : "") + unit + " · " + t.optString("tenant_name")
                                    + (t.optBoolean("active", true) ? "" : " (moved out)");
                            tenantNames.put(t.optString("tenant_identifier"), t.optString("tenant_name"));
                            items.add(new spinnerItems(t.optString("tenant_identifier"), label));
                        }
                    } catch (Exception ignored) {
                        // Leave the list empty; the form still works without a tenant.
                    }
                    items.add(0, new spinnerItems("", items.isEmpty() ? "No tenants found" : "— Not for a tenant —"));
                    spnTenant.setAdapter(ReportSupport.spinnerAdapter(this, items));
                },
                error -> spnTenant.setAdapter(ReportSupport.spinnerAdapter(this,
                        Arrays.asList(new spinnerItems("", "— Not for a tenant —"))))));
        spnTenant.setAdapter(ReportSupport.spinnerAdapter(this,
                Arrays.asList(new spinnerItems("", "Loading tenants…"))));
        ReportSupport.onItem(spnTenant, item -> {
            destinations[0] = new JSONArray();
            fillSaved.run();
            if (!ReportSupport.filled(item.getId())) {
                return;
            }
            if (ReportSupport.text(etName).isEmpty() && tenantNames.containsKey(item.getId())) {
                etName.setText(tenantNames.get(item.getId()));
            }
            Map<String, String> tq = new HashMap<>();
            tq.put("ownerid", ownerId);
            tq.put("tenant", item.getId());
            ReportSupport.enqueue(this, new FormRequest(ReportSupport.withQuery(conf.getEQUITYURL() + "payees.php", tq),
                    response -> {
                        try {
                            JSONArray found = new JSONObject(response).optJSONArray("destinations");
                            destinations[0] = found == null ? new JSONArray() : found;
                        } catch (Exception ignored) {
                            destinations[0] = new JSONArray();
                        }
                        fillSaved.run();
                    },
                    error -> fillSaved.run()));
        });
        ReportSupport.onItem(spnSaved, item -> {
            if (!ReportSupport.filled(item.getId())) {
                return;
            }
            JSONObject d = destinations[0].optJSONObject(Integer.parseInt(item.getId()));
            if (d == null) {
                return;
            }
            if ("mobile".equals(d.optString("kind"))) {
                etMobile.setText(d.optString("value"));
                return;
            }
            etAccount.setText(d.optString("value"));
            String code = d.optString("bank_code");
            String channel = ReportSupport.spinnerId(spnChannel);
            if (!ReportSupport.filled(code)) {
                return;
            }
            // Same switching as the web: a KCB account goes KCB-to-KCB, an Equity one within Equity.
            if (BANK_KCB.equals(bank[0])) {
                if ("01".equals(code)) {
                    spnChannel.setSelection(Math.max(0, spinnerIndex(spnChannel, CH_KCB_INTERNAL)));
                    return;
                }
                if (CH_KCB_INTERNAL.equals(channel)) {
                    spnChannel.setSelection(Math.max(0, spinnerIndex(spnChannel, CH_EFT)));
                }
            } else if ("68".equals(code)) {
                spnChannel.setSelection(Math.max(0, spinnerIndex(spnChannel, CH_WITHIN_EQUITY)));
                return;
            } else if (CH_WITHIN_EQUITY.equals(channel)) {
                spnChannel.setSelection(Math.max(0, spinnerIndex(spnChannel, CH_PESALINK_ACCOUNT)));
            }
            int at = spinnerIndex(spnBankPick, code);
            if (at >= 0) {
                spnBankPick.setSelection(at);
            } else {
                spnBankPick.setSelection(spinnerIndex(spnBankPick, "other"));
                etBank.setText(code);
            }
        });

        // Is KCB outbound switched on? (list.php summary carries the banks' flags; no secrets.)
        Map<String, String> sq = new HashMap<>();
        sq.put("kind", "summary");
        sq.put("owner", ownerId);
        ReportSupport.enqueue(this, new FormRequest(ReportSupport.withQuery(conf.getEQUITYURL() + "list.php", sq),
                response -> {
                    try {
                        JSONArray banks = new JSONObject(response).optJSONArray("banks");
                        for (int i = 0; banks != null && i < banks.length(); i++) {
                            JSONObject b = banks.getJSONObject(i);
                            if (BANK_KCB.equals(b.optString("code"))) {
                                kcbOutbound[0] = b.optBoolean("outbound", false);
                            }
                        }
                    } catch (Exception ignored) {
                        // Keep the warning on: safer than hiding it.
                    }
                    applyBank.run();
                },
                error -> { }));
        applyBank.run();

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("New transfer")
                .setView(content)
                .setPositiveButton("Send", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String channel = ReportSupport.spinnerId(spnChannel);
            boolean kcb = BANK_KCB.equals(bank[0]);
            boolean phone = toPhone(channel);
            String amount = ReportSupport.moneyInput(etAmount);
            String name = ReportSupport.text(etName);
            String mobile = ReportSupport.text(etMobile);
            String account = ReportSupport.text(etAccount).replaceAll("\\s+", "");
            String bankPick = ReportSupport.spinnerId(spnBankPick);
            String bankCode = "other".equals(bankPick) ? ReportSupport.text(etBank) : bankPick;
            String password = ReportSupport.text(etPassword);
            boolean pesalink = CH_PESALINK_ACCOUNT.equals(channel) || CH_PESALINK_MOBILE.equals(channel);
            if (!ReportSupport.filled(amount) || ReportSupport.moneyValue(amount) <= 0) {
                UiNotifier.snack(this, "Enter the amount to send.");
                return;
            }
            if (!kcb && pesalink && ReportSupport.moneyValue(amount) < 100) {
                UiNotifier.snack(this, "PesaLink transfers must be at least KSh 100.");
                return;
            }
            if (!ReportSupport.filled(name)) {
                UiNotifier.snack(this, "Enter the recipient's name.");
                return;
            }
            if (phone && !ReportSupport.filled(mobile)) {
                UiNotifier.snack(this, "Enter the recipient's mobile number.");
                return;
            }
            if (!phone && !ReportSupport.filled(account)) {
                UiNotifier.snack(this, "Enter the recipient's account number.");
                return;
            }
            if (kcb && CH_KCB_INTERNAL.equals(channel) && account.length() > 10) {
                UiNotifier.snack(this, "KCB account numbers are at most 10 characters.");
                return;
            }
            if (needsBank(bank[0], channel) && !(ReportSupport.filled(bankCode) && bankCode.matches("\\d{2,4}"))) {
                UiNotifier.snack(this, "Choose the recipient's bank.");
                return;
            }
            if (!ReportSupport.filled(password)) {
                UiNotifier.snack(this, "Enter your password to authorise.");
                return;
            }
            String tenantId = ReportSupport.spinnerId(spnTenant);
            String reference = newReference(kcb, pesalink);
            String where = phone ? normalisePhone(mobile)
                    : account + (needsBank(bank[0], channel) ? " (bank " + bankCode + ")" : "");
            new AlertDialog.Builder(this)
                    .setTitle("Send KSh " + ReportSupport.money(amount) + "?")
                    .setMessage("From the " + (kcb ? "KCB" : "Equity") + " account\nTo " + name + "\n" + where
                            + "\nvia " + ReportSupport.spinnerName(spnChannel) + "\nReference " + reference
                            + "\n\nIt stays pending until the bank confirms it. Refresh after a minute.")
                    .setPositiveButton("Send now", (c, w) -> {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                        TransferDone done = (okay, message) -> {
                            if (okay) {
                                dialog.dismiss();
                            } else {
                                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                            }
                            UiNotifier.snack(BankPayments.this, message);
                            switchView(VIEW_TRANSFERS);
                        };
                        if (kcb) {
                            sendKcb(channel, amount, ReportSupport.spinnerId(spnPurpose), tenantId,
                                    ReportSupport.text(etDescription), name, account, bankCode, reference, password, done);
                        } else {
                            sendEquity(channel, amount, tenantId, ReportSupport.text(etDescription), name,
                                    phone ? normalisePhone(mobile) : "", phone ? "" : account,
                                    needsBank(bank[0], channel) ? bankCode : "", reference, password, done);
                        }
                    })
                    .setNegativeButton("Back", null)
                    .show();
        }));
        dialog.show();
    }

    private interface TransferDone {
        void finished(boolean ok, String message);
    }

    /**
     * Made here, not on the server, so the same transfer always carries the same reference
     * (the server refuses a reference it has seen). Equity PesaLink: exactly 12 digits;
     * other Equity channels: 12-20 letters/digits; KCB: at most 12.
     */
    private static String newReference(boolean kcb, boolean pesalink) {
        String day = new java.text.SimpleDateFormat("yyMMdd", java.util.Locale.US).format(new java.util.Date());
        java.security.SecureRandom random = new java.security.SecureRandom();
        if (pesalink) {
            return day + String.format(java.util.Locale.US, "%06d", random.nextInt(1000000));
        }
        String hex = Long.toHexString(random.nextLong() & Long.MAX_VALUE).toUpperCase(java.util.Locale.US);
        hex = ("0000000000" + hex).substring(hex.length() + 10 - 8);
        return kcb ? "K" + day + hex.substring(0, 5) : "3PM" + day + hex;
    }

    private void sendEquity(String channel, String amount, String tenantId, String description, String name,
                            String mobile, String account, String bankCode, String reference, String password,
                            TransferDone done) {
        String[] fields = {"username", "password", "channel", "amount", "description", "reference", "tenant",
                "destination_name", "destination_mobileNumber", "destination_accountNumber",
                "destination_bankCode", "destination_walletName"};
        String[] data = {username, password, channel, amount, description, reference, tenantId,
                name, mobile, account, bankCode, CH_WALLET.equals(channel) ? "Mpesa" : ""};
        ApiClient.get().postOnce(this, conf.getEQUITYURL() + "initiate.php", fields, data, new ApiClient.Callback() {
            @Override
            public void onSuccess(String result) {
                boolean ok = UiNotifier.jsonSuccess(result);
                done.finished(ok, UiNotifier.userMessage(result, ok
                        ? "Transfer submitted. It stays pending until the bank confirms. Refresh in a minute."
                        : "The bank did not accept the transfer."));
            }

            @Override
            public void onError(String message) {
                // The request may still have reached the bank: show the list, not a retry.
                done.finished(true, message + " Check Outbound before sending again.");
            }
        });
    }

    /** kcb/transfer.php takes JSON only, like the web form. */
    private void sendKcb(String channel, String amount, String purpose, String tenantId, String description,
                         String name, String account, String bankCode, String reference, String password,
                         TransferDone done) {
        JSONObject body = new JSONObject();
        try {
            JSONObject dest = new JSONObject();
            dest.put("name", name);
            dest.put("accountNumber", account);
            if (!CH_KCB_INTERNAL.equals(channel)) {
                dest.put("bankCode", bankCode);
            }
            body.put("channel", channel);
            body.put("amount", amount);
            body.put("purpose", purpose);
            body.put("tenant", tenantId == null ? "" : tenantId);
            body.put("description", description);
            body.put("destination", dest);
            body.put("reference", reference);
            body.put("username", username);
            body.put("password", password);
        } catch (Exception e) {
            done.finished(false, "Couldn't prepare the transfer.");
            return;
        }
        final byte[] bytes = body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        StringRequest request = new StringRequest(com.android.volley.Request.Method.POST, conf.getKCBURL() + "transfer.php",
                result -> {
                    String message = "Accepted by KCB — reference " + reference;
                    boolean ok = false;
                    try {
                        JSONObject json = new JSONObject(result);
                        ok = json.optBoolean("ok", false);
                        message = json.optString("message", json.optString("error", message));
                    } catch (Exception ignored) {
                        // fall through with the default message
                    }
                    done.finished(ok, ok ? message : "KCB did not accept the transfer: " + message);
                },
                error -> {
                    // KCB answers errors with 4xx/5xx and a JSON body; show its reason. A 401 here means
                    // a wrong password, not an expired sign-in, so do not sign the user out.
                    String reason = VolleyErrors.message(error);
                    boolean reached = error != null && error.networkResponse != null;
                    if (reached && error.networkResponse.data != null) {
                        try {
                            JSONObject json = new JSONObject(new String(error.networkResponse.data,
                                    java.nio.charset.StandardCharsets.UTF_8));
                            reason = json.optString("error", reason);
                        } catch (Exception ignored) {
                            // keep the generic reason
                        }
                    }
                    done.finished(!reached && error != null, reached ? reason
                            : reason + " Check Outbound before sending again.");
                }) {
            @Override
            public String getBodyContentType() {
                return "application/json; charset=utf-8";
            }

            @Override
            public byte[] getBody() {
                return bytes;
            }

            @Override
            public Map<String, String> getHeaders() {
                Map<String, String> headers = new HashMap<>();
                String token = SessionManager.get(BankPayments.this).getToken();
                if (ReportSupport.filled(token)) {
                    headers.put("X-PManager-Token", token);
                }
                return headers;
            }
        };
        request.setShouldCache(false);
        request.setRetryPolicy(new com.android.volley.DefaultRetryPolicy(45000, 0, 1f));
        ReportSupport.enqueue(this, request);
    }

    /** Banks want 2547XXXXXXXX; accept the forms people actually type. */
    private static String normalisePhone(String raw) {
        String digits = raw == null ? "" : raw.replaceAll("\\D", "");
        if (digits.length() == 10 && digits.startsWith("0")) {
            return "254" + digits.substring(1);
        }
        if (digits.length() == 9 && (digits.startsWith("7") || digits.startsWith("1"))) {
            return "254" + digits;
        }
        return digits;
    }

    private void switchView(String target) {
        int index = -1;
        for (int i = 0; i < spnView.getCount(); i++) {
            if (target.equals(String.valueOf(spnView.getItemAtPosition(i)))) {
                index = i;
                break;
            }
        }
        if (index >= 0 && spnView.getSelectedItemPosition() != index) {
            spnView.setSelection(index); // the selection listener reloads
        } else {
            load();
        }
    }
}
