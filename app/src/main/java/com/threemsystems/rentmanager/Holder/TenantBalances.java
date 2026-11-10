package com.threemsystems.rentmanager.Holder;

import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.threemsystems.rentmanager.Config;
import com.threemsystems.rentmanager.DateUi;
import com.threemsystems.rentmanager.R;
import com.threemsystems.rentmanager.ReportColumn;
import com.threemsystems.rentmanager.ReportSupport;
import com.threemsystems.rentmanager.ReportTableHost;
import com.threemsystems.rentmanager.ScreenNav;
import com.threemsystems.rentmanager.SessionManager;
import com.threemsystems.rentmanager.spinnerItems;

import org.json.JSONArray;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;

/** Every tenant with the latest rent and utility balance as at a date (web: Tenant Balances). */
public class TenantBalances extends AppCompatActivity {
    private Spinner spnProperty, spnStatus, spnShow;
    private TextView summary;
    private final ArrayList<spinnerItems> properties = new ArrayList<>();
    private final ArrayList<HashMap<String, String>> rows = new ArrayList<>();
    private JSONArray loaded = new JSONArray();
    private String asAt;
    private ReportTableHost table;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_tenant_balances);
        ScreenNav.bind(this);

        spnProperty = findViewById(R.id.spnBalProperty);
        spnStatus = findViewById(R.id.spnBalStatus);
        spnShow = findViewById(R.id.spnBalShow);
        summary = findViewById(R.id.tvSummary);
        EditText date = findViewById(R.id.dteBalAsAt);

        table = ReportTableHost.attach(this).setEmpty("No tenants match these filters.");
        // name, unit and balances first: they must be readable without scrolling sideways on a phone
        table.setColumns(
                ReportColumn.center("#", "#", 32),
                ReportColumn.of("tenant", "Tenant", 120),
                ReportColumn.of("unit", "Unit", 70),
                ReportColumn.money("combined", "Combined"),
                ReportColumn.money("rent_bal", "Rent bal."),
                ReportColumn.money("bills_bal", "Bills bal."),
                ReportColumn.of("status", "Status", 90),
                ReportColumn.of("property", "Property", 130),
                ReportColumn.of("id_no", "ID No.", 120),
                ReportColumn.of("tel", "Tel.", 120)
        );

        asAt = DateUi.format(Calendar.getInstance());
        date.setText(asAt);
        DateUi.bindPicker(this, date, iso -> {
            asAt = iso;
            load();
        });

        ReportSupport.bindChoices(spnStatus, "All", "Active", "Inactive");
        ReportSupport.bindChoices(spnShow, "All tenants", "In debt", "On credit");
        AdapterView.OnItemSelectedListener rebind = new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                bind();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        };
        spnStatus.setOnItemSelectedListener(rebind);
        spnShow.setOnItemSelectedListener(rebind);
        ReportSupport.onItem(spnProperty, item -> load());

        ReportSupport.loadRows(this, Config.getInstance().getSERVERURL() + "list_properties.php",
                "owner_id", SessionManager.get(this).getOwnerId(),
                list -> ReportSupport.fillNamed(spnProperty, properties, list,
                        "property_code", "property_name", "All properties"));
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
        String status = ReportSupport.selectedText(spnStatus);
        String show = ReportSupport.selectedText(spnShow);
        BigDecimal rentTotal = BigDecimal.ZERO, billsTotal = BigDecimal.ZERO, debt = BigDecimal.ZERO, credit = BigDecimal.ZERO;
        int debtors = 0, creditors = 0;
        rows.clear();
        for (int i = 0; i < loaded.length(); i++) {
            JSONObject json = loaded.optJSONObject(i);
            if (json == null) {
                continue;
            }
            BigDecimal combined = ReportSupport.moneyAmount(json.optString("balance"));
            int sign = combined.signum();
            if (!"All".equals(status) && !status.equalsIgnoreCase(json.optString("active"))) {
                continue;
            }
            if (("In debt".equals(show) && sign <= 0) || ("On credit".equals(show) && sign >= 0)) {
                continue;
            }
            if (sign > 0) {
                debtors++;
                debt = debt.add(combined);
            } else if (sign < 0) {
                creditors++;
                credit = credit.add(combined.negate());
            }
            rentTotal = rentTotal.add(ReportSupport.moneyAmount(json.optString("rent_balance")));
            billsTotal = billsTotal.add(ReportSupport.moneyAmount(json.optString("bills_balance")));
            HashMap<String, String> item = new HashMap<>();
            item.put("#", String.valueOf(rows.size() + 1));
            item.put("tenant", json.optString("tenant_name"));
            item.put("id_no", ReportSupport.displayOrDash(json.optString("tenant_identifier")));
            item.put("tel", ReportSupport.displayOrDash(json.optString("tenant_tel")));
            item.put("property", ReportSupport.displayOrDash(json.optString("property_name")));
            item.put("unit", ReportSupport.displayOrDash(ReportSupport.opt(json, "unit_name", "unit_code")));
            item.put("status", ReportSupport.displayOrDash(json.optString("active")));
            item.put("rent_bal", ReportSupport.money(json.optString("rent_balance")));
            item.put("bills_bal", ReportSupport.money(json.optString("bills_balance")));
            item.put("combined", ReportSupport.money(combined));
            rows.add(item);
        }
        int count = rows.size();
        if (count > 0) {
            HashMap<String, String> footer = new HashMap<>();
            for (String key : new String[]{"#", "id_no", "tel", "property", "unit", "status"}) {
                footer.put(key, "");
            }
            footer.put("tenant", "TOTAL");
            footer.put("rent_bal", ReportSupport.money(rentTotal));
            footer.put("bills_bal", ReportSupport.money(billsTotal));
            footer.put("combined", ReportSupport.money(rentTotal.add(billsTotal)));
            ReportSupport.markFooter(footer);
            rows.add(footer);
        }
        summary.setText(count + " tenants  ·  In debt: " + debtors + " (KES " + ReportSupport.money(debt)
                + ")  ·  On credit: " + creditors + " (KES " + ReportSupport.money(credit)
                + ")  ·  Net KES " + ReportSupport.money(debt.subtract(credit)));
        table.setRows(rows);
    }
}
