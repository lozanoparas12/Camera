package com.example.fakecamera;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class DummyReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        // no-op receiver; present so module managers can detect the APK as a module
    }
}
