package org.busya.contacts;

import android.content.Intent;
import android.service.quicksettings.TileService;

/** Quick Settings tile that opens the ICE / medical card, also from the lock screen. */
public class IceQuickTileService extends TileService {
    @Override
    public void onClick() {
        Intent i = new Intent(this, IceMedicalActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivityAndCollapse(i);
    }
}
