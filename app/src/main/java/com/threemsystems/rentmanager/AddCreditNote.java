package com.threemsystems.rentmanager;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.textfield.TextInputLayout;

import java.util.Calendar;

/** Posts a credit note (reduces one tenant's rent balance) or a debit note (adds a charge). Opened from Credit & debit notes. */
public class AddCreditNote extends AppCompatActivity {
    public static final String EXTRA_TENANT_ID = "tenant_identifier";
    public static final String EXTRA_TENANT_NAME = "tenant_name";
    public static final String EXTRA_PROPERTY = "property_code";
    public static final String EXTRA_UNIT = "unit_code";
    public static final String EXTRA_UNIT_NAME = "unit_name";
    public static final String EXTRA_BALANCE = "balance";
    public static final String EXTRA_DEBIT = "debit_note";

    private EditText amount, date, ref, desc;
    private Spinner mode;
    private Button save;
    private ProgressBar progress;
    private String creditDate;
    private boolean debit;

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
        debit = getIntent().getBooleanExtra(EXTRA_DEBIT, false);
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
                + (debit ? ". A debit note adds a charge to it, for example damage or a penalty."
                : ". A credit note reduces it; a negative balance is credit."));
        if (debit) {
            showDebitNote();
        }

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

    private void showDebitNote() {
        ((TextView) findViewById(R.id.toolbar_title)).setText("Post debit note");
        ((TextView) findViewById(R.id.tvCreditDateLabel)).setText("Date");
        findViewById(R.id.tvCreditModeLabel).setVisibility(View.GONE);
        mode.setVisibility(View.GONE);
        ((TextInputLayout) findViewById(R.id.tilCreditAmount)).setHint("Amount (KSh)");
        ((TextInputLayout) findViewById(R.id.tilCreditDesc)).setHint("Reason (shown on the statement)");
        save.setText("Save debit note");
    }

    private void save(String tenantId) {
        String value = ReportSupport.moneyInput(amount);
        if (!ReportSupport.filled(value) || ReportSupport.moneyAmount(value).signum() <= 0) {
            UiNotifier.snack(this, debit ? "Enter an amount greater than zero." : "Enter a credit amount greater than zero.");
            return;
        }
        if (debit && !ReportSupport.filled(ReportSupport.text(desc))) {
            UiNotifier.snack(this, "Give the reason for the charge. The tenant sees it on the statement.");
            return;
        }
        ReportSupport.submit(this, progress, save, debit ? "save_debitnote.php" : "save_creditnote.php",
                new String[]{"tenant_identifier", "property_code", "unit_code", "amount", "nDate", "mode", "refno", "description"},
                new String[]{tenantId, getIntent().getStringExtra(EXTRA_PROPERTY), getIntent().getStringExtra(EXTRA_UNIT),
                        value, creditDate, ReportSupport.selectedText(mode), ReportSupport.text(ref), ReportSupport.text(desc)},
                debit ? "Debit note saved." : "Credit note saved.",
                debit ? "Couldn't save the debit note. Try again." : "Couldn't save the credit note. Try again.");
    }
}
