package com.jaccdroid.xperiaparts;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/** Quick Settings tile that captures a full bug report. */
public class QSBugReport extends TileService {

    @Override
    public void onStartListening() {
        final Tile tile = getQsTile();
        tile.setState(Tile.STATE_INACTIVE);
        tile.updateTile();
    }

    @Override
    public void onClick() {
        final boolean started = BugReport.capture("quick settings tile");
        Toast.makeText(this, started ? R.string.bugreport_started : R.string.bugreport_failed,
                Toast.LENGTH_LONG).show();
    }
}
