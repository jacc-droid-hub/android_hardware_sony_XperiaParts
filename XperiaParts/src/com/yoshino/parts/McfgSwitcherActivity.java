package com.yoshino.parts;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.PowerManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Modem config picker for MCFG devices, laid out like CustomizationSelector's on the others:
 * the selection and the active profile, a button back to automatic, and a searchable list.
 * Picking forces that profile from the next boot (the switcher applies it before the modem starts).
 */
public class McfgSwitcherActivity extends Activity {

    private ListView mList;
    private final List<McfgModem.Profile> mProfiles = new ArrayList<>();

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        setContentView(R.layout.mcfg_switcher);
        setTitle(R.string.modem_config);

        ((TextView) findViewById(R.id.selection)).setText(McfgModem.isForced()
                ? getString(R.string.modem_status_forced, McfgModem.forcedId())
                : getString(R.string.modem_status_auto));
        final String active = McfgModem.label(McfgModem.activeProfile());
        ((TextView) findViewById(R.id.current_modem)).setText(active.isEmpty()
                ? getString(R.string.modem_status_none) : active);

        final Button restore = findViewById(R.id.restore_button);
        restore.setEnabled(McfgModem.isForced());
        restore.setOnClickListener(v -> confirm(getString(R.string.modem_config_auto), null));

        mProfiles.addAll(McfgModem.profiles());
        mList = findViewById(R.id.modem_list);
        show("");
        ((EditText) findViewById(R.id.search_modem)).addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                show(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });
    }

    private void show(String search) {
        final String query = search.toLowerCase(Locale.ROOT);
        final List<McfgModem.Profile> shown = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        for (McfgModem.Profile p : mProfiles) {
            final String label = p.label() + " (" + p.id + ")";
            if (label.toLowerCase(Locale.ROOT).contains(query)) {
                shown.add(p);
                labels.add(label);
            }
        }
        mList.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, labels));
        mList.setOnItemClickListener((parent, view, position, id) ->
                confirm(labels.get(position), shown.get(position).id));
    }

    /** Apply a forced profile id, or automatic selection for null, then offer the reboot. */
    private void confirm(String what, String id) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.modem_verify_title)
                .setMessage(getString(R.string.modem_verify_text, what))
                .setPositiveButton(R.string.modem_reboot_now, (d, w) -> {
                    if (id == null)
                        McfgModem.setAutomatic();
                    else
                        McfgModem.force(id);
                    getSystemService(PowerManager.class).reboot(null);
                })
                .setNegativeButton(R.string.cancel_button_label, null)
                .show();
    }
}
