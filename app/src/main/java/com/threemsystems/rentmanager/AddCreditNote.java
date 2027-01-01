package com.threemsystems.rentmanager;

import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.util.Calendar;

/** Posts a credit note that reduces one tenant's rent balance. Opened from Credit adjustments. */
public class AddCreditNote extends AppCompatActivity {
    public static final String EXTRA_TENANT_ID = "tenant_identifier";
    public static final String EXTRA_TENANT_NAME = "tenant_name";
    public static final String EXTRA_PROPERTY = "property_code";
    public static final String EXTRA_UNIT = "unit_code";
    public static final String EXTRA_UNIT_NAME = "unit_name";
    public static final String EXTRA_BALANCE = "balance";

    private EditText amount, date, ref, desc;
    private Spinner mode;
    private Button save;
    private ProgressBar progress;
    private String creditDate;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_credit_note);
        ScreenNav.bind(this);

        String tenantId = getIntent().getStringExtra(EXTRA_TENANT_ID);
        if (!ReportSupport.filled(tenantId)) {
            finish();
            return;
        }
        TextView tenant = findViewById(R.id.tvCreditTenant);
        TextView balance = findViewById(R.id.tvCreditBalance);
        amount = findViewById(R.id.etCreditAmount);
        date = findViewById(R.id.dteCreditDate);
        ref = findViewById(R.id.etCreditRef);
        desc = findViewById(R.id.etCreditDesc);
        mode = findViewById(R.id.spnCreditMode);
        save = findViewById(R.id.btnCreditSave);
        progress = findViewById(R.id.creditprogress);

        tenant.setText(getIntent().getStringExtra(EXTRA_TENANT_NAME) + "  ·  " + getIntent().getStringExtra(EXTRA_UNIT_NAME));
        balance.setText("Current rent balance: KES " + getIntent().getStringExtra(EXTRA_BALANCE)
                + ". A credit note reduces it; a negative balance is credit.");

        creditDate = DateUi.format(Calendar.getInstance());
        date.setText(creditDate);
        DateUi.bindPicker(this, date, iso -> creditDate = iso);
        ReportSupport.bindMoney(amount);
        ReportSupport.bindChoices(mode, "Adjustment", "M-Pesa", "Cash", "Bank Transfer");

        findViewById(R.id.btnCreditClose).setOnClickListener(v -> finish());
        findViewById(R.id.btnCreditReset).setOnClickListener(v -> {
            amount.setText("");
            ref.setText("");
            desc.setText("");
        });
        save.setOnClickListener(v -> save(tenantId));
    }

    private void save(String tenantId) {
        String value = ReportSupport.moneyInput(amount);
        if (!ReportSupport.filled(value) || ReportSupport.moneyAmount(value).signum() <= 0) {
            UiNotifier.snack(this, "Enter a credit amount greater than zero.");
            return;
        }
        ReportSupport.submit(this, progress, save, "save_creditnote.php",
                new String[]{"tenant_identifier", "property_code", "unit_code", "amount", "nDate", "mode", "refno", "description"},
                new String[]{tenantId, getIntent().getStringExtra(EXTRA_PROPERTY), getIntent().getStringExtra(EXTRA_UNIT),
                        value, creditDate, ReportSupport.selectedText(mode), ReportSupport.text(ref), ReportSupport.text(desc)},
                "Credit note saved.", "Couldn't save the credit note. Try again.");
    }
}
