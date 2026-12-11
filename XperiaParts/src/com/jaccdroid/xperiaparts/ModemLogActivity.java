package com.jaccdroid.xperiaparts;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Modem log for MCFG devices: what Sony's switcher (modem-switcher), ModemConfig and XperiaParts
 * logged since boot, from logcat (they keep no log file of their own, unlike CustomizationSelector).
 * Older lines may have rotated out of the log buffer.
 */
public class ModemLogActivity extends Activity {

    private static final String[] COMMAND = {
            "logcat", "-d", "-b", "main,system,radio", "-v", "time", "-s",
            "modem-switcher:V", "ModemConfigReceiver:V", "XperiaPartsMcfg:V",
            "XperiaPartsQcomModem:V" };

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        setContentView(R.layout.modem_log);
        setTitle(R.string.logs);
        final TextView text = findViewById(R.id.log_text);
        final ScrollView scroll = findViewById(R.id.log_scroll);
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            final StringBuilder log = new StringBuilder();
            try {
                final Process process = Runtime.getRuntime().exec(COMMAND);
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (!line.startsWith("-----"))
                            log.append(line).append('\n');
                    }
                }
                process.waitFor();
            } catch (Exception e) {
                log.append(e);
            }
            main.post(() -> {
                text.setText(log.length() > 0 ? log : getString(R.string.logs_empty));
                scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
            });
        }, "ModemLog").start();
    }
}
