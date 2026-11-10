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
 * Money moving through the bank (Equity/Jenga), mirroring the web app's Equity panel.
 *
 * The first three lists match the web Payments page. "Inbound" is what Equity reported
 * (and M-Pesa prompts we sent). "Payment links" are requests waiting for the tenant to pay.
 * "Transfers out" is money leaving the collection account. "Awaiting assignment" holds
 * successful payments whose tenant could not be worked out; tap a row to post it.
 * "Auto-posted" shows what has already been credited. Creating a link or a transfer
 * asks for the password again because these move money.
 */
public class BankPayments extends AppCompatActivity {
    private static final String VIEW_INBOUND = "Inbound";
    private static final String VIEW_UNMATCHED = "Awaiting assignment";
    private static final String VIEW_POSTED = "Auto-posted";
    private static final String VIEW_LINKS = "Payment links";
    private static final String VIEW_TRANSFERS = "Transfers out";
    private static final String ACTION_REFRESH = "Refresh";
    private static final String ACTION_DISMISS = "Dismiss selected";
    private static final String ACTION_LINK = "Send payment link";
    private static final String ACTION_TRANSFER = "New transfer";

    private static final String CH_WALLET = "mobile_wallet";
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
            hint.setText("What Equity has reported, plus M-Pesa prompts sent from here. "
                    + "Equity is a real bank event. Simulator was created inside PManager and is not in Jenga. "
                    + "A pending M-Pesa row is still waiting on Safaricom.");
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
            hint.setText("Payments received through Equity are posted to tenants automatically. "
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
                    ReportColumn.of("channel", "Via", 110),
                    ReportColumn.of("ref", "Reference", 150),
                    ReportColumn.of("bank", "Bank Ref", 140),
                    ReportColumn.of("to", "Recipient", 150),
                    ReportColumn.of("dest", "Number / Account", 130),
                    ReportColumn.money("amount", "Amount", 110),
                    ReportColumn.of("status", "Status", 100)
            );
            hint.setText("Money leaving the Equity account. Pending means it was sent and the bank has not confirmed yet; refresh after a minute. "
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
                item.put("event", ReportSupport.displayOrDash(json.optString("event_type")));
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
                    "event", "source", "txn", "bill", "posted")) {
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
        if ("EQUITY".equalsIgnoreCase(source)) {
            return "Equity";
        }
        return ReportSupport.displayOrDash(source);
    }

    private static String statusLabel(String status) {
        if (status == null || status.isEmpty()) {
            return "-";
        }
        switch (status.toUpperCase()) {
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
                return "Mobile wallet";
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
                UiNotifier.snack(this, "Select a waiting payment first.");
                return;
            }
            confirmDismiss(row);
        }
    }

    private void confirmDismiss(HashMap<String, String> row) {
        new AlertDialog.Builder(this)
                .setTitle("Dismiss payment?")
                .setMessage("KES " + row.get("amount") + " from " + row.get("payer")
                        + " will be hidden from this list. It stays in the bank log and can still be assigned later.")
                .setPositiveButton("Dismiss", (d, w) -> {
                    String[] fields = {"action", "event_id", "user", "reason"};
                    String[] data = {"dismiss", row.get("event_id"), username, "dismissed from mobile"};
                    ApiClient.get().post(this, conf.getEQUITYURL() + "assign.php", fields, data, new ApiClient.Callback() {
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

        summary.setText("KES " + row.get("amount") + " paid by " + row.get("payer")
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
            ApiClient.get().post(this, conf.getEQUITYURL() + "assign.php", fields, data, new ApiClient.Callback() {
                @Override
                public void onSuccess(String result) {
                    if (UiNotifier.jsonSuccess(result)) {
                        dialog.dismiss();
                        UiNotifier.snack(BankPayments.this, "KES " + row.get("amount") + " posted to " + tenantName + ".");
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
            ApiClient.get().post(this, conf.getEQUITYURL() + "paylink.php", fields, data, new ApiClient.Callback() {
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

    /* ---- outbound transfer ---------------------------------------------------- */

    private void showTransferDialog() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_equity_transfer, null, false);
        Spinner spnChannel = content.findViewById(R.id.spnTransferChannel);
        Spinner spnWallet = content.findViewById(R.id.spnTransferWallet);
        View rowWallet = content.findViewById(R.id.rowTransferWallet);
        View tilMobile = content.findViewById(R.id.tilTransferMobile);
        View tilAccount = content.findViewById(R.id.tilTransferAccount);
        View tilBank = content.findViewById(R.id.tilTransferBank);
        EditText etAmount = content.findViewById(R.id.etTransferAmount);
        EditText etName = content.findViewById(R.id.etTransferName);
        EditText etMobile = content.findViewById(R.id.etTransferMobile);
        EditText etAccount = content.findViewById(R.id.etTransferAccount);
        EditText etBank = content.findViewById(R.id.etTransferBank);
        EditText etDescription = content.findViewById(R.id.etTransferDescription);
        EditText etPassword = content.findViewById(R.id.etTransferPassword);
        ReportSupport.bindMoney(etAmount);

        List<spinnerItems> channels = Arrays.asList(
                new spinnerItems(CH_WALLET, "Mobile wallet (M-Pesa / Equitel / Airtel)"),
                new spinnerItems(CH_PESALINK_MOBILE, "Pesalink to a phone number"),
                new spinnerItems(CH_PESALINK_ACCOUNT, "Pesalink to a bank account"),
                new spinnerItems(CH_RTGS, "RTGS / EFT to a bank account"));
        spnChannel.setAdapter(ReportSupport.spinnerAdapter(this, channels));
        List<spinnerItems> wallets = Arrays.asList(
                new spinnerItems("Mpesa", "M-Pesa"),
                new spinnerItems("Equitel", "Equitel"),
                new spinnerItems("Airtel", "Airtel Money"));
        spnWallet.setAdapter(ReportSupport.spinnerAdapter(this, wallets));
        ReportSupport.onItem(spnChannel, item -> {
            boolean toPhone = CH_WALLET.equals(item.getId()) || CH_PESALINK_MOBILE.equals(item.getId());
            tilMobile.setVisibility(toPhone ? View.VISIBLE : View.GONE);
            rowWallet.setVisibility(CH_WALLET.equals(item.getId()) ? View.VISIBLE : View.GONE);
            tilAccount.setVisibility(toPhone ? View.GONE : View.VISIBLE);
            tilBank.setVisibility(CH_WALLET.equals(item.getId()) ? View.GONE : View.VISIBLE);
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("New transfer")
                .setView(content)
                .setPositiveButton("Send", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String channel = ReportSupport.spinnerId(spnChannel);
            boolean toPhone = CH_WALLET.equals(channel) || CH_PESALINK_MOBILE.equals(channel);
            String amount = ReportSupport.moneyInput(etAmount);
            String name = ReportSupport.text(etName);
            String mobile = ReportSupport.text(etMobile);
            String account = ReportSupport.text(etAccount);
            String bank = ReportSupport.text(etBank);
            String password = ReportSupport.text(etPassword);
            if (!ReportSupport.filled(amount) || ReportSupport.moneyValue(amount) <= 0) {
                UiNotifier.snack(this, "Enter the amount to send.");
                return;
            }
            if (!ReportSupport.filled(name)) {
                UiNotifier.snack(this, "Enter the recipient's name.");
                return;
            }
            if (toPhone && !ReportSupport.filled(mobile)) {
                UiNotifier.snack(this, "Enter the recipient's mobile number.");
                return;
            }
            if (!toPhone && !ReportSupport.filled(account)) {
                UiNotifier.snack(this, "Enter the recipient's bank account number.");
                return;
            }
            if (!CH_WALLET.equals(channel) && !ReportSupport.filled(bank)) {
                UiNotifier.snack(this, "Enter the recipient's bank code.");
                return;
            }
            if (!ReportSupport.filled(password)) {
                UiNotifier.snack(this, "Enter your password to authorise.");
                return;
            }
            String where = toPhone ? normalisePhone(mobile) : account + " (bank " + bank + ")";
            new AlertDialog.Builder(this)
                    .setTitle("Send KES " + ReportSupport.money(amount) + "?")
                    .setMessage("To " + name + "\n" + where + "\nvia " + ReportSupport.spinnerName(spnChannel)
                            + "\n\nIt stays pending until Equity confirms it. Refresh after a minute.")
                    .setPositiveButton("Send now", (c, w) -> {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                        String[] fields = {"username", "password", "channel", "amount", "description",
                                "destination_name", "destination_mobileNumber", "destination_accountNumber",
                                "destination_bankCode", "destination_walletName"};
                        String[] data = {username, password, channel, amount, ReportSupport.text(etDescription),
                                name, toPhone ? normalisePhone(mobile) : "", toPhone ? "" : account,
                                CH_WALLET.equals(channel) ? "" : bank,
                                CH_WALLET.equals(channel) ? ReportSupport.spinnerId(spnWallet) : ""};
                        ApiClient.get().post(this, conf.getEQUITYURL() + "initiate.php", fields, data, new ApiClient.Callback() {
                            @Override
                            public void onSuccess(String result) {
                                if (UiNotifier.jsonSuccess(result)) {
                                    dialog.dismiss();
                                    UiNotifier.snack(BankPayments.this, UiNotifier.userMessage(result, "Transfer submitted. It stays pending until the bank confirms. Refresh in a minute."));
                                } else {
                                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                                    UiNotifier.snack(BankPayments.this, UiNotifier.userMessage(result, "The bank did not accept the transfer."));
                                }
                                switchView(VIEW_TRANSFERS);
                            }

                            @Override
                            public void onError(String message) {
                                // The request may still have reached the bank: show the list, not a retry.
                                dialog.dismiss();
                                UiNotifier.snack(BankPayments.this, message + " Check Transfers out before sending again.");
                                switchView(VIEW_TRANSFERS);
                            }
                        });
                    })
                    .setNegativeButton("Back", null)
                    .show();
        }));
        dialog.show();
    }

    /** Jenga wants 2547XXXXXXXX; accept the forms people actually type. */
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
