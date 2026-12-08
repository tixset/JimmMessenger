package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import androidx.appcompat.app.AlertDialog;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageButton;
import androidx.appcompat.widget.PopupMenu;
import android.widget.TextView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import androidx.preference.PreferenceManager;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.ui.PopupMenuIcons;
import org.jimm.android.state.AppState;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Locale;

public class TrafficActivity extends AppCompatActivity {
    private static final String PRICE = "traffic_unit_price";
    private static final String UNIT = "traffic_unit";
    private static final String CURRENCY = "traffic_currency";
    private static final String[] CURRENCIES = {"USD", "RUB", "EUR"};
    private static final int[] UNITS = {R.string.traffic_kb, R.string.traffic_mb, R.string.traffic_gb};
    private TextView body;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_text_screen);

        TextView title = findViewById(R.id.textScreenTitle);
        body = findViewById(R.id.textScreenBody);
        status = findViewById(R.id.textScreenStatus);
        ImageButton backButton = findViewById(R.id.textScreenBackButton);
        ImageButton menuButton = findViewById(R.id.textScreenMenuButton);

        title.setText(R.string.ui_traffic);
        backButton.setOnClickListener(v -> finish());
        menuButton.setVisibility(View.VISIBLE);
        menuButton.setOnClickListener(this::showTrafficMenu);
        status.setOnClickListener(v -> showResetDialog());
        android.widget.Button tariff = findViewById(R.id.textScreenAction);
        tariff.setText(R.string.traffic_tariff);
        tariff.setVisibility(View.VISIBLE);
        tariff.setOnClickListener(v -> showTariffDialog());
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        AppState state = AppState.get(this);
        long sent = state.getTrafficSent();
        long received = state.getTrafficReceived();
        var prefs = PreferenceManager.getDefaultSharedPreferences(this);
        int unit = unitIndex(prefs.getInt(UNIT, 0));
        BigDecimal quantity = BigDecimal.valueOf(sent).add(BigDecimal.valueOf(received))
                .divide(BigDecimal.valueOf(1L << (10 * (unit + 1))));
        var number = NumberFormat.getNumberInstance(locale());
        number.setMaximumFractionDigits(6);
        String totals = getString(R.string.traffic_usage, sent, received, number.format(quantity), getString(UNITS[unit]));
        String stored = prefs.getString(PRICE, "");
        if (stored.isEmpty()) {
            body.setText(totals + "\n\n" + getString(R.string.traffic_no_tariff));
        } else {
            var price = new BigDecimal(stored);
            Currency currency = Currency.getInstance(prefs.getString(CURRENCY, "USD"));
            var money = NumberFormat.getCurrencyInstance(locale());
            money.setCurrency(currency);
            money.setMaximumFractionDigits(currency.getDefaultFractionDigits());
            String rate = number.format(price) + " " + currency.getCurrencyCode() + " / " + getString(UNITS[unit]);
            body.setText(totals + "\n\n" + getString(R.string.traffic_rate, rate)
                    + "\n" + getString(R.string.traffic_estimate, money.format(price.multiply(quantity))));
        }
        status.setText(R.string.ui_tap_here_to_reset_traffic);
    }

    private Locale locale() {
        return getResources().getConfiguration().getLocales().get(0);
    }

    private static int unitIndex(int index) {
        return index >= 0 && index < UNITS.length ? index : 0;
    }

    private void showTariffDialog() {
        var prefs = PreferenceManager.getDefaultSharedPreferences(this);
        var form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        form.setPadding(padding, 0, padding, 0);
        EditText price = ProxySettingsDialog.field(form, getString(R.string.traffic_price), "",
                android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        price.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789.,"));
        var number = NumberFormat.getNumberInstance(locale());
        number.setGroupingUsed(false);
        number.setMaximumFractionDigits(8);
        String stored = prefs.getString(PRICE, "");
        if (!stored.isEmpty()) price.setText(number.format(new BigDecimal(stored)));

        String[] unitNames = new String[UNITS.length];
        for (int i = 0; i < UNITS.length; i++) unitNames[i] = getString(UNITS[i]);
        Spinner unit = addChoice(form, R.string.traffic_unit, unitNames, unitIndex(prefs.getInt(UNIT, 0)));
        String[] currencies = new String[CURRENCIES.length];
        for (int i = 0; i < CURRENCIES.length; i++) {
            currencies[i] = Currency.getInstance(CURRENCIES[i]).getDisplayName(locale()) + " (" + CURRENCIES[i] + ")";
        }
        Spinner currency = addChoice(form, R.string.traffic_currency, currencies,
                Math.max(0, java.util.Arrays.asList(CURRENCIES).indexOf(prefs.getString(CURRENCY, "USD"))));

        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle(R.string.traffic_tariff).setView(form)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.traffic_clear_tariff, (d, w) -> {
                    prefs.edit().remove(PRICE).apply();
                    refresh();
                })
                .setPositiveButton(R.string.ui_save, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String input = price.getText().toString().trim().replace(',', '.');
            if (!input.matches("(?:[0-9]{1,9}(?:[.][0-9]{0,8})?|[.][0-9]{1,8})")) {
                price.setError(getString(R.string.traffic_invalid_price));
                return;
            }
            prefs.edit().putString(PRICE, new BigDecimal(input).stripTrailingZeros().toPlainString())
                    .putInt(UNIT, unit.getSelectedItemPosition())
                    .putString(CURRENCY, CURRENCIES[currency.getSelectedItemPosition()]).apply();
            refresh();
            dialog.dismiss();
        }));
        dialog.show();
    }

    private Spinner addChoice(LinearLayout form, int title, String[] choices, int selected) {
        var label = new TextView(this);
        label.setText(title);
        var spinner = new Spinner(this);
        spinner.setId(View.generateViewId());
        label.setLabelFor(spinner.getId());
        var adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, choices);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        form.addView(label);
        form.addView(spinner);
        return spinner;
    }

    private void showTrafficMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.setGravity(Gravity.END);
        popup.getMenu().add(0, R.id.action_reset_traffic, 0, R.string.traffic_reset_counters)
                .setIcon(R.drawable.ic_contact_delete);
        popup.setOnMenuItemClickListener(this::onTrafficMenuClick);
        PopupMenuIcons.show(popup, anchor);
    }

    private boolean onTrafficMenuClick(MenuItem item) {
        if (item.getItemId() == R.id.action_reset_traffic) {
            showResetDialog();
            return true;
        }
        return false;
    }

    private void showResetDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_reset_traffic)
                .setMessage(R.string.ui_reset_sent_received_counters)
                .setPositiveButton(R.string.ui_reset, (d, w) -> {
                    AppState state = AppState.get(this);
                    state.resetTraffic();
                    state.save(this);
                    refresh();
                })
                .setNegativeButton(R.string.ui_cancel, null)
                .show();
    }
}
