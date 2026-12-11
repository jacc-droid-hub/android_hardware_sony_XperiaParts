package com.jaccdroid.xperiaparts;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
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
 * The modem config picker on every device that can pick one (see Modem): the selection and the
 * active config, a button back to automatic, and a searchable list. Picking forces that config
 * and restarts the phone so the modem loads it.
 */
public class ModemConfigActivity extends Activity {

    private ListView mList;
    private final List<Modem.Profile> mProfiles = new ArrayList<>();

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        setContentView(R.layout.modem_config);
        setTitle(R.string.modem_config);

        ((TextView) findViewById(R.id.selection)).setText(Modem.selection(this));
        if (Modem.type(this) == Modem.Type.QCOM)
            ((TextView) findViewById(R.id.switch_hint)).setText(R.string.modem_switch_qcom);
        final String active = Modem.active(this, 0);
        ((TextView) findViewById(R.id.current_modem)).setText(active.isEmpty()
                ? getString(R.string.modem_status_none) : active);

        final Button restore = findViewById(R.id.restore_button);
        restore.setEnabled(Modem.isForced(this));
        restore.setOnClickListener(v -> confirm(getString(R.string.modem_config_auto), null));

        mProfiles.addAll(Modem.profiles(this));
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
        final List<Modem.Profile> shown = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        for (Modem.Profile p : mProfiles) {
            if (p.label.toLowerCase(Locale.ROOT).contains(query)) {
                shown.add(p);
                labels.add(p.label);
            }
        }
        mList.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, labels));
        mList.setOnItemClickListener((parent, view, position, id) ->
                confirm(labels.get(position), shown.get(position).id));
    }

    /** Apply a forced config id, or automatic selection for null, then restart. */
    private void confirm(String what, String id) {
        final boolean qcom = Modem.type(this) == Modem.Type.QCOM;
        new AlertDialog.Builder(this)
                .setTitle(R.string.modem_verify_title)
                .setMessage(getString(qcom ? R.string.modem_verify_text_qcom
                        : R.string.modem_verify_text, what))
                .setPositiveButton(qcom ? R.string.modem_apply_now : R.string.modem_reboot_now,
                        (d, w) -> {
                            Modem.apply(this, id);
                            if (qcom)
                                finish();
                        })
                .setNegativeButton(R.string.cancel_button_label, null)
                .show();
    }
}
