package com.ai.app.my;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Lightweight transparent Activity to request MediaProjection Screen Share consent
 * cleanly without disturbing SplashActivity or background Live sessions.
 * Sketchware Pro compatible (Java 7/8, zero lambdas).
 */
public class ScreenShareRequestActivity extends Activity {

    private static final int REQ_MEDIA_PROJECTION = 5901;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm == null) {
                Toast.makeText(this, "Screen Share not supported on this device.", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            Intent captureIntent = mpm.createScreenCaptureIntent();
            startActivityForResult(captureIntent, REQ_MEDIA_PROJECTION);
        } catch (Exception e) {
            Toast.makeText(this, "Screen Share error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_MEDIA_PROJECTION) {
            if (resultCode == RESULT_OK && data != null) {
                Intent svc = new Intent(this, LiyaScreenVisionService.class);
                svc.setAction(LiyaScreenVisionService.ACTION_START);
                svc.putExtra(LiyaScreenVisionService.EXTRA_RESULT_CODE, resultCode);
                svc.putExtra(LiyaScreenVisionService.EXTRA_RESULT_DATA, data);
                try {
                    if (Build.VERSION.SDK_INT >= 26) {
                        startForegroundService(svc);
                    } else {
                        startService(svc);
                    }
                    Toast.makeText(this, "Screen Vision started!", Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(this, "Unable to start Screen Vision: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            } else {
                Toast.makeText(this, "Screen Share cancelled.", Toast.LENGTH_SHORT).show();
            }
        }
        finish();
    }
}
