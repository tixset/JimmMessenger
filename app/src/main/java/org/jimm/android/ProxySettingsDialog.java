package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import androidx.appcompat.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Toast;

import org.jimm.legacy.transport.ProxyTunnel;

import java.util.ArrayList;
import java.util.List;

final class ProxySettingsDialog {
    private ProxySettingsDialog() {}

    static String summary(Context context, SharedPreferences prefs, String prefix) {
        String mode = ConnectionSettings.proxyMode(prefs, prefix);
        if (mode.equals("INHERIT")) {
            return context.getString(R.string.proxy_inherit);
        }
        ProxyTunnel.Type type = ProxyTunnel.Type.valueOf(mode);
        String host = prefs.getString(prefix + "host", "");
        if (type == ProxyTunnel.Type.DIRECT) return context.getString(R.string.proxy_direct);
        return host.isEmpty() ? type.label : type.label + " · " + host;
    }

    static void show(Context context, SharedPreferences prefs, String prefix, Runnable onSave) {
        boolean account = prefix.equals("acc_proxy_");
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * context.getResources().getDisplayMetrics().density);
        form.setPadding(padding, 0, padding, 0);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(form);

        List<String> modes = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        if (account) {
            modes.add("INHERIT");
            labels.add(context.getString(R.string.proxy_inherit));
        }
        for (ProxyTunnel.Type type : ProxyTunnel.Type.values()) {
            modes.add(type.name());
            labels.add(type == ProxyTunnel.Type.DIRECT ? context.getString(R.string.proxy_direct) : type.label);
        }
        Spinner selector = new Spinner(context);
        var adapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        selector.setAdapter(adapter);
        form.addView(selector);
        selector.setSelection(modes.indexOf(ConnectionSettings.proxyMode(prefs, prefix)));
        EditText host = field(form, context.getString(R.string.proxy_hostname), prefs.getString(prefix + "host", ""),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText port = field(form, context.getString(R.string.proxy_port_label), prefs.getString(prefix + "port", ""), InputType.TYPE_CLASS_NUMBER);
        EditText user = field(form, context.getString(R.string.label_username), prefs.getString(prefix + "username", ""), InputType.TYPE_CLASS_TEXT);
        EditText password = field(form, context.getString(R.string.ui_password), CredentialStore.passwordForEditing(prefs, prefix),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        selector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String mode = modes.get(position);
                boolean proxy = !mode.equals("INHERIT") && !mode.equals("DIRECT");
                boolean socks4 = mode.equals("SOCKS4") || mode.equals("SOCKS4A");
                int visibility = proxy ? View.VISIBLE : View.GONE;
                host.setVisibility(visibility);
                port.setVisibility(visibility);
                user.setVisibility(visibility);
                password.setVisibility(proxy && !socks4 ? View.VISIBLE : View.GONE);
                user.setHint(socks4 ? R.string.proxy_id_optional : R.string.proxy_user_optional);
                if (proxy) port.setHint(context.getString(R.string.proxy_port_hint, ProxyTunnel.Type.valueOf(mode).defaultPort));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle(account ? R.string.ui_proxy_override : R.string.ui_proxy)
                .setView(scroll)
                .setPositiveButton(R.string.ui_save, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String mode = modes.get(selector.getSelectedItemPosition());
            String proxyHost = host.getText().toString().trim();
            String proxyPort = port.getText().toString().trim();
            String username = user.getText().toString();
            String secret = password.getText().toString();
            if (mode.equals("INHERIT") || mode.equals("DIRECT")) secret = "";
            if (!mode.equals("INHERIT") && !mode.equals("DIRECT")) {
                ProxyTunnel.Type type = ProxyTunnel.Type.valueOf(mode);
                if (type == ProxyTunnel.Type.SOCKS4 || type == ProxyTunnel.Type.SOCKS4A) secret = "";
                try {
                    int number = proxyPort.isEmpty() ? type.defaultPort : ConnectionSettings.port(proxyPort, "Proxy port");
                    new ProxyTunnel(type, proxyHost, number, username, secret);
                } catch (IllegalArgumentException ex) {
                    Toast.makeText(context, UiErrors.describe(context, ex), Toast.LENGTH_LONG).show();
                    return;
                }
            }
            SharedPreferences.Editor edit = prefs.edit().putString(prefix + "type", mode)
                    .putString(prefix + "host", proxyHost).putString(prefix + "port", proxyPort)
                    .putString(prefix + "username", username);
            try {
                CredentialStore.write(edit, CredentialStore.proxyKey(prefs, prefix), secret);
                if (!edit.commit()) throw new IllegalArgumentException("Could not save proxy settings");
            } catch (IllegalArgumentException ex) {
                password.setError(UiErrors.describe(context, ex));
                return;
            }
            dialog.dismiss();
            onSave.run();
        }));
        dialog.show();
    }

    static EditText field(LinearLayout parent, String hint, String value, int inputType) {
        EditText input = new EditText(parent.getContext());
        input.setSingleLine(true);
        input.setHint(hint);
        input.setInputType(inputType);
        input.setText(value);
        parent.addView(input);
        return input;
    }
}
