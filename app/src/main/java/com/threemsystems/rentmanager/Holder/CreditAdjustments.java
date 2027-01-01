package com.threemsystems.rentmanager.Holder;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.threemsystems.rentmanager.AddCreditNote;
import com.threemsystems.rentmanager.Config;
import com.threemsystems.rentmanager.DateUi;
import com.threemsystems.rentmanager.R;
import com.threemsystems.rentmanager.ReportColumn;
import com.threemsystems.rentmanager.ReportSupport;
import com.threemsystems.rentmanager.ReportTableHost;
import com.threemsystems.rentmanager.ScreenNav;
import com.threemsystems.rentmanager.SessionManager;
import com.threemsystems.rentmanager.UiNotifier;
import com.threemsystems.rentmanager.spinnerItems;

import org.json.JSONArray;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;

/** Tenant credit positions on the rent statement, and posting a credit or debit note (web: Credit & Debit Notes). */
public class CreditAdjustments extends AppCompatActivity {
    private static final String ACTION_CREDIT = "Post credit note";
    private static final String ACTION_DEBIT = "Post debit note";
    private Spinner spnProperty, spnShow;
    private TextView summary;
    private final ArrayList<spinnerItems> properties = new ArrayList<>();
    private final ArrayList<HashMap<String, String>> rows = new ArrayList<>();
    private JSONArray loaded = new JSONArray();
    private String asAt;
    private boolean ready;
    private ReportTableHost table;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_credit_adjustments);
        ScreenNav.bind(this);

        spnProperty = findViewById(R.id.spnCrProperty);
        spnShow = findViewById(R.id.spnCrShow);
        Spinner spnAction = findViewById(R.id.spnCrAction);
        summary = findViewById(R.id.tvSummary);
        EditText date = findViewById(R.id.dteCrAsAt);

        table = ReportTableHost.attach(this).setEmpty("No tenants match these filters.");
        // name, unit and balance first: they must be readable without scrolling sideways on a phone
        table.setColumns(
                ReportColumn.center("#", "#", 32),
                ReportColumn.of("tenant", "Tenant", 120),
                ReportColumn.of("unit", "Unit", 70),
                ReportColumn.money("balance", "Balance"),
                ReportColumn.money("credit", "Credit"),
                ReportColumn.money("rent", "Rent"),
                ReportColumn.of("status", "Status", 90),
                ReportColumn.of("id_no", "ID No.", 120),
                ReportColumn.of("tel", "Tel.", 120)
        );

        asAt = DateUi.format(Calendar.getInstance());
        date.setText(asAt);
        DateUi.bindPicker(this, date, iso -> {
            asAt = iso;
            load();
        });

        ReportSupport.bindChoices(spnShow, "All tenants", "Credit holders only");
        spnShow.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                bind();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        ReportSupport.bindActionSpinner(spnAction, Arrays.asList(ACTION_CREDIT, ACTION_DEBIT), new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                postNote(ACTION_DEBIT.equals(ReportSupport.selectedAction(parent)));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        if (!SessionManager.get(this).canManagePortfolio()) { // staff and administrators view only
            spnAction.setVisibility(View.GONE);
            findViewById(R.id.tvCrActionLabel).setVisibility(View.GONE);
        }
        ReportSupport.onItem(spnProperty, item -> {
            ready = true;
            load();
        });

        ReportSupport.loadRows(this, Config.getInstance().getSERVERURL() + "list_properties.php",
                "owner_id", SessionManager.get(this).getOwnerId(),
                list -> ReportSupport.fillNamed(spnProperty, properties, list,
                        "property_code", "property_name", "All properties"));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ready) {
            load();
        }
    }

    private void load() {
        Map<String, String> params = new HashMap<>();
        params.put("pcode", ReportSupport.spinnerId(spnProperty));
        params.put("end_date", asAt);
        ReportSupport.loadRows(this, Config.getInstance().getSERVERURL() + "select_tenantbalances.php", params, list -> {
            loaded = list;
            bind();
        });
    }

    private void bind() {
        boolean creditOnly = !"All tenants".equals(ReportSupport.selectedText(spnShow));
        BigDecimal credit = BigDecimal.ZERO, outstanding = BigDecimal.ZERO;
        int holders = 0;
        rows.clear();
        for (int i = 0; i < loaded.length(); i++) {
            JSONObject json = loaded.optJSONObject(i);
            if (json == null) {
                continue;
            }
            // credit notes act on the rent statement, so this screen uses the rent balance only
            BigDecimal balance = ReportSupport.moneyAmount(json.optString("rent_balance"));
            boolean inCredit = balance.signum() < 0;
            if (creditOnly && !inCredit) {
                continue;
            }
            if (inCredit) {
                holders++;
                credit = credit.add(balance.negate());
            } else {
                outstanding = outstanding.add(balance);
            }
            HashMap<String, String> item = new HashMap<>();
            item.put("#", String.valueOf(rows.size() + 1));
            item.put("tenant", json.optString("tenant_name"));
            item.put("id_no", ReportSupport.displayOrDash(json.optString("tenant_identifier")));
            item.put("tel", ReportSupport.displayOrDash(json.optString("tenant_tel")));
            item.put("unit", ReportSupport.displayOrDash(ReportSupport.opt(json, "unit_name", "unit_code")));
            item.put("status", ReportSupport.displayOrDash(json.optString("active")));
            item.put("rent", ReportSupport.money(json.optString("rent_payable")));
            item.put("balance", ReportSupport.money(balance));
            item.put("credit", inCredit ? ReportSupport.money(balance.negate()) : "-");
            item.put("tenant_identifier", json.optString("tenant_identifier"));
            item.put("property_code", json.optString("property_code"));
            item.put("unit_code", json.optString("unit_code"));
            rows.add(item);
        }
        summary.setText("Tenants with credit: " + holders + "  ·  Total credit KES " + ReportSupport.money(credit)
                + "  ·  Total outstanding KES " + ReportSupport.money(outstanding));
        table.setRows(rows);
    }

    private void postNote(boolean debit) {
        HashMap<String, String> row = table.selectedRow();
        if (row == null || !ReportSupport.filled(row.get("tenant_identifier"))) {
            UiNotifier.snack(this, "Tap the tenant first.");
            return;
        }
        Intent intent = new Intent(this, AddCreditNote.class);
        intent.putExtra(AddCreditNote.EXTRA_TENANT_ID, row.get("tenant_identifier"));
        intent.putExtra(AddCreditNote.EXTRA_TENANT_NAME, row.get("tenant"));
        intent.putExtra(AddCreditNote.EXTRA_PROPERTY, row.get("property_code"));
        intent.putExtra(AddCreditNote.EXTRA_UNIT, row.get("unit_code"));
        intent.putExtra(AddCreditNote.EXTRA_UNIT_NAME, row.get("unit"));
        intent.putExtra(AddCreditNote.EXTRA_BALANCE, row.get("balance"));
        intent.putExtra(AddCreditNote.EXTRA_DEBIT, debit);
        startActivity(intent);
    }
}
