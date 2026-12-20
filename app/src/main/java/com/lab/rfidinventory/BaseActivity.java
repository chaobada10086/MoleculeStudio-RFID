package com.lab.rfidinventory;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;

public abstract class BaseActivity extends Activity {
    protected DatabaseHelper db;
    protected AppSettings settings;
    protected RfidManager rfid;
    protected MoleculeStudioClient msClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        db = DatabaseHelper.getInstance(this);
        settings = new AppSettings(this);
        rfid = RfidManager.getInstance(this);
        msClient = new MoleculeStudioClient(settings);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }

    /**
     * Hardware UHF gun trigger key codes on Android 6.0 handhelds (F4=134, gun=275, plus common 139/280/293).
     */
    protected boolean isTriggerKey(int keyCode) {
        return keyCode == 134 || keyCode == 275 || keyCode == 139 || keyCode == 280 || keyCode == 293;
    }
}
