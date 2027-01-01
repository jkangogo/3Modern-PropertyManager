package com.threemsystems.rentmanager.Holder;

import com.threemsystems.rentmanager.ApiClient;
import com.threemsystems.rentmanager.Config;
import com.threemsystems.rentmanager.DateUi;
import com.threemsystems.rentmanager.R;
import com.threemsystems.rentmanager.ReportSupport;
import com.threemsystems.rentmanager.ScreenNav;
import com.threemsystems.rentmanager.SessionManager;
import com.threemsystems.rentmanager.UiNotifier;
import com.threemsystems.rentmanager.spinnerItems;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.telephony.SmsManager;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/**
 * Send a message: SMS to tenants, sent from this phone's own SIM.
 * Invoice and payment messages are built per tenant from the server's data;
 * reminders and general messages use the text typed on screen.
 */
public class MessageActivity extends AppCompatActivity {
    private static final int MY_PERMISSIONS_REQUEST_SEND_SMS = 0;

    // Labels shown in the "Message type" list.
    private static final String TYPE_INVOICE = "Invoice summary";
    private static final String TYPE_PAYMENT = "Payment receipt";
    private static final String TYPE_REMINDER = "Rent reminder";
    private static final String TYPE_GENERAL = "General message";

    // Values the server expects (unchanged).
    private static final String ALL = "All";
    private static final String CONTACT_ALL = "All Tenants";
    private static final String CONTACT_SELECTED = "Selected Tenants";

    private static final String NAME_TAG = "Dear <client name>";
    private static final String SIGN_OFF = "Thank you,\nProperty Management";

    Spinner recipient;
    EditText message, smsmonth;
    TextView monthLabel, messageHint;
    Button send;
    String sms_month;
    String msg_type = TYPE_INVOICE;
    String propertycode, propertyname, unitcode, unitname, tenantid, tenantname;

    ArrayList<spinnerItems> propertyspinnerlist = new ArrayList<>();
    ArrayList<spinnerItems> unitspinnerlist = new ArrayList<>();
    ArrayList<spinnerItems> tenantpinnerlist = new ArrayList<>();
    private Spinner property_spinner, unit_spinner, msgtype;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_message);
        ScreenNav.bind(this);
        recipient = findViewById(R.id.spnRecipient);
        message = findViewById(R.id.etMessage);
        msgtype = findViewById(R.id.spMSGtype);
        smsmonth = findViewById(R.id.etsmsmonth);
        monthLabel = findViewById(R.id.tvSmsMonthLabel);
        messageHint = findViewById(R.id.tvMessageHint);
        send = findViewById(R.id.btnSend);
        property_spinner = findViewById(R.id.spnPropertysms);
        unit_spinner = findViewById(R.id.spnUnitsms);

        ArrayList<String> types = new ArrayList<>();
        types.add(TYPE_INVOICE);
        types.add(TYPE_PAYMENT);
        types.add(TYPE_REMINDER);
        types.add(TYPE_GENERAL);
        ArrayAdapter<String> typeAdapter = ReportSupport.stringAdapter(this, types);
        msgtype.setAdapter(typeAdapter);

        checkForSmsPermission();

        property_spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                spinnerItems item = ReportSupport.selected(parent);
                if (item == null) {
                    return;
                }
                propertycode = item.getId();
                propertyname = item.getName();
                unitspinnerlist.clear();
                ReportSupport.loadRows(MessageActivity.this, Config.getInstance().getSERVERURL() + "list_propertyunits.php",
                        "property_code", propertycode,
                        rows -> ReportSupport.fillSpinner(unit_spinner, unitspinnerlist, rows, "unit_code", "unit_name",
                                new spinnerItems(ALL, "All units")));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        unit_spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                spinnerItems item = ReportSupport.selected(parent);
                if (item == null) {
                    return;
                }
                unitcode = item.getId();
                unitname = item.getName();
                tenantpinnerlist.clear();
                ReportSupport.loadRows(MessageActivity.this, Config.getInstance().getSERVERURL() + "list_tenantidname.php",
                        "unit_code", unitcode,
                        rows -> ReportSupport.fillSpinner(recipient, tenantpinnerlist, rows, "tenant_identifier", "tenant_name",
                                new spinnerItems(ALL, "All tenants")));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        recipient.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                spinnerItems item = ReportSupport.selected(parent);
                if (item == null) {
                    return;
                }
                tenantid = item.getId();
                tenantname = item.getName();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        msgtype.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                msg_type = String.valueOf(typeAdapter.getItem(position));
                applyMessageType();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        DateUi.bindPicker(this, smsmonth, iso -> sms_month = iso);

        send.setOnClickListener(v -> confirmAndSend());

        String idNo = SessionManager.get(this).getOwnerId();
        ReportSupport.loadRows(this, Config.getInstance().getSERVERURL() + "list_properties.php", "owner_id", idNo,
                rows -> {
                    ReportSupport.fillSpinner(property_spinner, propertyspinnerlist, rows, "property_code", "property_name");
                    if (propertyspinnerlist.isEmpty()) {
                        UiNotifier.snack(MessageActivity.this, "You don't have any properties yet, so there is no one to message.");
                    }
                });
    }

    private boolean isAutoBuilt() {
        return TYPE_INVOICE.equals(msg_type) || TYPE_PAYMENT.equals(msg_type);
    }

    /** Shows the month field and a fixed preview for invoice/payment messages, or an editable template otherwise. */
    private void applyMessageType() {
        boolean auto = isAutoBuilt();
        monthLabel.setVisibility(auto ? View.VISIBLE : View.GONE);
        smsmonth.setVisibility(auto ? View.VISIBLE : View.GONE);
        message.setEnabled(!auto);
        if (TYPE_INVOICE.equals(msg_type)) {
            messageHint.setText("Each tenant gets their own invoice for the chosen month, filled in automatically. Water and electricity lines appear only when they were billed. The balance is everything the tenant owes today, after all invoices and payments recorded so far.");
            message.setText("Hello <first name>,\nYour invoice for <month>:\nRent: KSh …\nWater: KSh …\nElectricity: KSh …\nTotal this month: KSh …\nBalance due: KSh …\n" + SIGN_OFF);
        } else if (TYPE_PAYMENT.equals(msg_type)) {
            messageHint.setText("Each tenant gets a receipt for their latest payment in the chosen month, filled in automatically. The last line shows what they still owe today (\"Balance due\"), that they are in credit (\"In credit\"), or that they are fully paid up.");
            message.setText("Hello <first name>,\nWe received your payment of KSh … on <date>.\nM-Pesa code: …\nBank ref: …\nBalance due: KSh …\n" + SIGN_OFF);
        } else if (TYPE_REMINDER.equals(msg_type)) {
            messageHint.setText("You can edit this text. \"" + NAME_TAG + "\" is replaced with each tenant's first name. Sent to all tenants, it goes only to those owing more than KSh 1,000.");
            message.setText(NAME_TAG + ",\nThis is a friendly reminder that rent is due on or before the 5th of the month.\nFor any queries, please reply to this number.\n" + SIGN_OFF);
        } else {
            messageHint.setText("You can edit this text. \"" + NAME_TAG + "\" is replaced with each tenant's first name.");
            message.setText(NAME_TAG + ",\nWe hope you are enjoying your stay. For any queries, complaints or compliments, please reply to this number.\n" + SIGN_OFF);
        }
    }

    private boolean allUnits() {
        return !ReportSupport.filled(unitcode) || ReportSupport.same(unitcode, ALL);
    }

    private boolean allTenants() {
        return !ReportSupport.filled(tenantid) || ReportSupport.same(tenantid, ALL);
    }

    /** Tenant ids in the chosen unit, joined the way the server expects ("id1;id2"). */
    private String unitTenantIds() {
        StringBuilder ids = new StringBuilder();
        for (spinnerItems item : tenantpinnerlist) {
            if (item == null || !ReportSupport.filled(item.getId()) || ReportSupport.same(item.getId(), ALL)) {
                continue;
            }
            if (ids.length() > 0) {
                ids.append(';');
            }
            ids.append(item.getId());
        }
        return ids.toString();
    }

    private void confirmAndSend() {
        if (!hasSmsPermission()) {
            UiNotifier.snack(this, "Allow this app to send SMS first. If you denied it before, turn it on in Settings > Apps > PManager > Permissions.");
            checkForSmsPermission();
            return;
        }
        if (!ReportSupport.filled(propertycode)) {
            UiNotifier.snack(this, "Choose a property first.");
            return;
        }
        String month = ReportSupport.filled(sms_month) ? sms_month : String.valueOf(smsmonth.getText()).trim();
        if (isAutoBuilt() && !ReportSupport.filled(month)) {
            UiNotifier.snack(this, "Choose the month for the " + (TYPE_INVOICE.equals(msg_type) ? "invoices." : "payments."));
            return;
        }
        if (!isAutoBuilt() && !ReportSupport.filled(String.valueOf(message.getText()))) {
            UiNotifier.snack(this, "Type a message before sending.");
            return;
        }
        sms_month = month;

        final String contactType;
        final String ids;
        final String who;
        if (!allTenants()) {
            contactType = CONTACT_SELECTED;
            ids = tenantid;
            who = ReportSupport.filled(tenantname) ? tenantname : "the selected tenant";
        } else if (!allUnits()) {
            ids = unitTenantIds();
            if (!ReportSupport.filled(ids)) {
                UiNotifier.snack(this, "Unit " + unitname + " has no tenants to message.");
                return;
            }
            contactType = CONTACT_SELECTED;
            who = "all tenants in unit " + unitname;
        } else {
            contactType = CONTACT_ALL;
            ids = "";
            String place = ReportSupport.filled(propertyname) ? propertyname : "this property";
            who = TYPE_REMINDER.equals(msg_type)
                    ? "tenants in " + place + " who owe more than KSh 1,000"
                    : "all tenants in " + place;
        }

        String what = msg_type.toLowerCase(Locale.US);
        new AlertDialog.Builder(this)
                .setTitle("Send " + what + "?")
                .setMessage("This sends an SMS to " + who + " from this phone. Normal SMS charges apply.")
                .setPositiveButton("Send", (dialog, which) -> {
                    if (TYPE_INVOICE.equals(msg_type)) {
                        getMessageContent(contactType, "Invoices", ids);
                    } else if (TYPE_PAYMENT.equals(msg_type)) {
                        getMessageContent(contactType, "Payments", ids);
                    } else if (TYPE_REMINDER.equals(msg_type)) {
                        getTelephoneNums(contactType, "Reminder", ids);
                    } else {
                        getTelephoneNums(contactType, "generalsms", ids);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void reportResult(int sent, int total) {
        if (total == 0) {
            UiNotifier.snack(this, "No tenants with a phone number match these choices. Nothing was sent.");
        } else if (sent == total) {
            UiNotifier.snack(this, sent == 1 ? "Message sent to 1 tenant." : "Messages sent to " + sent + " tenants.");
        } else {
            UiNotifier.snack(this, "Sent " + sent + " of " + total + " messages. Check the phone numbers of the tenants who didn't get one.");
        }
    }

    protected void getTelephoneNums(String contacttype, String smstype, String idnumbers) {
        String smsMessage = String.valueOf(message.getText());
        send.setEnabled(false);
        String[] field = {"contacttype", "idnumbers", "pcode", "smstype"};
        String[] data = {contacttype, idnumbers, propertycode, smstype};
        ApiClient.get().postOnce(this, Config.getInstance().getSERVERURL() + "getTelnumbers.php", field, data, new ApiClient.Callback() {
            @Override
            public void onSuccess(String result) {
                send.setEnabled(true);
                JSONArray rows;
                try {
                    rows = new JSONArray(result);
                } catch (JSONException e) {
                    UiNotifier.snack(MessageActivity.this, "Couldn't load the tenants' phone numbers. Nothing was sent. Try again.");
                    return;
                }
                int sent = 0;
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject obj = rows.optJSONObject(i);
                    if (obj != null && sendSMS(obj.optString("name"), obj.optString("telno"), smsMessage)) {
                        sent++;
                    }
                }
                reportResult(sent, rows.length());
            }

            @Override
            public void onError(String error) {
                send.setEnabled(true);
                UiNotifier.snack(MessageActivity.this, error);
            }
        });
    }

    protected void getMessageContent(String contacttype, String messagetype, String idnumbers) {
        send.setEnabled(false);
        String[] field = {"messagetype", "idnumbers", "pcode", "contacttype", "sms_month"};
        String[] data = {messagetype, idnumbers, propertycode, contacttype, sms_month};
        ApiClient.get().postOnce(this, Config.getInstance().getSERVERURL() + "getMSGContent.php", field, data, new ApiClient.Callback() {
            @Override
            public void onSuccess(String result) {
                send.setEnabled(true);
                JSONArray rows;
                try {
                    rows = new JSONArray(result);
                } catch (JSONException e) {
                    UiNotifier.snack(MessageActivity.this, "Couldn't build the messages. Nothing was sent. Try again.");
                    return;
                }
                if (rows.length() == 0) {
                    UiNotifier.snack(MessageActivity.this, "No " + ("Invoices".equals(messagetype) ? "invoices" : "payments")
                            + " found for these tenants in that month. Nothing was sent.");
                    return;
                }
                int sent = 0;
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject object = rows.optJSONObject(i);
                    if (object == null) {
                        continue;
                    }
                    String first = object.optString("name").trim().split(" ", -1)[0];
                    StringBuilder msg = new StringBuilder("Hello ").append(first).append(",\n");
                    if ("Invoices".equals(messagetype)) {
                        msg.append("Your invoice for ").append(monthName(object.optString("invoice_month"))).append(":\n");
                        appendMoney(msg, "Rent", object.optString("rent"), true);
                        appendMoney(msg, "Water", object.optString("water_invoice"), false);
                        appendMoney(msg, "Electricity", object.optString("kplc_invoice"), false);
                        for (String item : object.optString("invoice_items").split(",", -1)) {
                            if (ReportSupport.filled(item)) {
                                msg.append(item.trim()).append('\n');
                            }
                        }
                        appendMoney(msg, "Total this month", object.optString("total_invoiced"), true);
                    } else {
                        msg.append("We received your payment of ").append(ksh(object.optString("pay_amount")))
                                .append(" on ").append(dayName(object.optString("pay_date"))).append(".\n");
                        appendIfFilled(msg, "M-Pesa code: ", object.optString("mpesacode"));
                        appendIfFilled(msg, "Bank ref: ", object.optString("refno"));
                    }
                    msg.append(balanceLine(object.optString("net_balance")));
                    msg.append(SIGN_OFF);
                    if (sendSMS(first, object.optString("telno"), msg.toString())) {
                        sent++;
                    }
                }
                reportResult(sent, rows.length());
            }

            @Override
            public void onError(String error) {
                send.setEnabled(true);
                UiNotifier.snack(MessageActivity.this, error);
            }
        });
    }

    private static BigDecimal amount(String raw) {
        if (raw == null) {
            return null;
        }
        String clean = raw.replace(",", "").trim();
        if (clean.isEmpty() || "null".equalsIgnoreCase(clean)) {
            return null;
        }
        try {
            return new BigDecimal(clean);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String ksh(BigDecimal value) {
        DecimalFormat format = new DecimalFormat(value.stripTrailingZeros().scale() > 0 ? "#,##0.00" : "#,##0");
        return "KSh " + format.format(value);
    }

    private static String ksh(String raw) {
        BigDecimal value = amount(raw);
        return value == null ? "KSh " + raw : ksh(value);
    }

    /** "Rent: KSh 10,000". Optional lines are left out when missing or zero. */
    private static void appendMoney(StringBuilder msg, String label, String raw, boolean always) {
        BigDecimal value = amount(raw);
        if (value == null || (!always && value.signum() == 0)) {
            if (always && value == null && ReportSupport.filled(raw)) {
                msg.append(label).append(": ").append(raw.trim()).append('\n');
            }
            return;
        }
        msg.append(label).append(": ").append(ksh(value)).append('\n');
    }

    /** Statement balance: positive = still owed, negative = paid ahead (credit). */
    private static String balanceLine(String raw) {
        BigDecimal value = amount(raw);
        if (value == null) {
            return "";
        }
        if (value.signum() > 0) {
            return "Balance due: " + ksh(value) + "\n";
        }
        if (value.signum() < 0) {
            return "In credit: " + ksh(value.negate()) + "\n";
        }
        return "Your account is fully paid up.\n";
    }

    private static Date isoDate(String raw) {
        if (raw == null || raw.trim().length() < 10) {
            return null;
        }
        try {
            return new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(raw.trim().substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }

    private static String monthName(String raw) {
        Date date = isoDate(raw);
        return date == null ? raw : new SimpleDateFormat("MMMM yyyy", Locale.US).format(date);
    }

    private static String dayName(String raw) {
        Date date = isoDate(raw);
        return date == null ? raw : new SimpleDateFormat("d MMM yyyy", Locale.US).format(date);
    }

    private static void appendIfFilled(StringBuilder msg, String label, String value) {
        if (ReportSupport.filled(value) && !"null".equalsIgnoreCase(value.trim())) {
            msg.append(label).append(value.trim()).append('\n');
        }
    }

    /** Sends one SMS (split into parts when longer than one SMS). Returns false if it could not be sent. */
    protected boolean sendSMS(String name, String contact, String msg) {
        if (contact == null || contact.trim().isEmpty() || msg == null || msg.trim().isEmpty()) {
            return false;
        }
        SmsManager smsManager = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? getSystemService(SmsManager.class)
                : SmsManager.getDefault();
        String text = msg.replace(NAME_TAG, "Dear " + (ReportSupport.filled(name) ? name.trim() : "tenant"));
        try {
            ArrayList<String> parts = smsManager.divideMessage(text);
            if (parts.size() > 1) {
                smsManager.sendMultipartTextMessage(contact.trim(), null, parts, null, null);
            } else {
                smsManager.sendTextMessage(contact.trim(), null, text, null, null);
            }
            return true;
        } catch (Exception e) {
            Log.e("PManager", "Could not send SMS", e);
            return false;
        }
    }

    private boolean hasSmsPermission() {
        return ActivityCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != MY_PERMISSIONS_REQUEST_SEND_SMS) {
            return;
        }
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            UiNotifier.snack(this, "SMS permission allowed. You can send messages now.");
        } else {
            UiNotifier.snack(this, "Without SMS permission this screen can't send messages. You can allow it later in Settings > Apps > PManager > Permissions.");
        }
    }

    private void checkForSmsPermission() {
        if (!hasSmsPermission()) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.SEND_SMS}, MY_PERMISSIONS_REQUEST_SEND_SMS);
        }
    }
}
