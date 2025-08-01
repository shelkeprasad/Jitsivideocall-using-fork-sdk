/*
 * Copyright @ 2017-present 8x8, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.jitsi.meet;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.RestrictionEntry;
import android.content.RestrictionsManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import com.oney.WebRTCModule.WebRTCModuleOptions;
import com.squareup.duktape.BuildConfig;

import org.jitsi.meet.sdk.JitsiMeet;
import org.jitsi.meet.sdk.JitsiMeetActivity;
import org.jitsi.meet.sdk.JitsiMeetConferenceOptions;
import org.webrtc.Logging;

import java.lang.reflect.Method;
import java.net.URL;
import java.util.Collection;

/**
 * The one and only Activity that the Jitsi Meet app needs. The
 * {@code Activity} is launched in {@code singleTask} mode, so it will be
 * created upon application initialization and there will be a single instance
 * of it. Further attempts at launching the application once it was already
 * launched will result in {@link MainActivity#onNewIntent(Intent)} being called.
 */
public class MainActivity extends JitsiMeetActivity {
    /**
     * The request code identifying requests for the permission to draw on top
     * of other apps. The value must be 16-bit and is arbitrarily chosen here.
     */
    private static final int OVERLAY_PERMISSION_REQUEST_CODE
        = (int) (Math.random() * Short.MAX_VALUE);

    /**
     * ServerURL configuration key for restriction configuration using {@link android.content.RestrictionsManager}
     */
    public static final String RESTRICTION_SERVER_URL = "SERVER_URL";

    /**
     * Broadcast receiver for restrictions handling
     */
    private BroadcastReceiver broadcastReceiver;

    /**
     * Flag if configuration is provided by RestrictionManager
     */
    private boolean configurationByRestrictions = false;

    /**
     * Default URL as could be obtained from RestrictionManager
     */
    private String defaultURL;

    // JitsiMeetActivity overrides
    //

    private DrawingView drawingView = null;
    private boolean isDrawingEnabled = false;
    private Button drawButton; // declare at the top
    private LinearLayout drawingToolbar;



    @Override
    protected void onCreate(Bundle savedInstanceState) {
        JitsiMeet.showSplashScreen(this);

        WebRTCModuleOptions options = WebRTCModuleOptions.getInstance();
        options.loggingSeverity = Logging.Severity.LS_ERROR;

        super.onCreate(null);


    }

    @Override
    protected boolean extraInitialize() {
      //  Log.d(this.getClass().getSimpleName(), "LIBRE_BUILD="+ BuildConfig.LIBRE_BUILD);

        // Setup Crashlytics and Firebase Dynamic Links
        // Here we are using reflection since it may have been disabled at compile time.
        try {
            Class<?> cls = Class.forName("org.jitsi.meet.GoogleServicesHelper");
            Method m = cls.getMethod("initialize", JitsiMeetActivity.class);
            m.invoke(null, this);
        } catch (Exception e) {
            // Ignore any error, the module is not compiled when LIBRE_BUILD is enabled.
        }

        // In Debug builds React needs permission to write over other apps in
        // order to display the warning and error overlays.
        if (BuildConfig.DEBUG) {
            if (!Settings.canDrawOverlays(this)) {
                Intent intent
                    = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));

                startActivityForResult(intent, OVERLAY_PERMISSION_REQUEST_CODE);

                return true;
            }
        }

        return false;
    }

    @Override
    protected void initialize() {
        broadcastReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                // As new restrictions including server URL are received,
                // conference should be restarted with new configuration.
                leave();
                recreate();
            }
        };
        registerReceiver(broadcastReceiver,
            new IntentFilter(Intent.ACTION_APPLICATION_RESTRICTIONS_CHANGED));

        resolveRestrictions();
        setJitsiMeetConferenceDefaultOptions();
        super.initialize();
    }

    @Override
    public void onDestroy() {
        if (broadcastReceiver != null) {
            unregisterReceiver(broadcastReceiver);
            broadcastReceiver = null;
        }

        super.onDestroy();
    }

    private void setJitsiMeetConferenceDefaultOptions() {

        // Set default options
        JitsiMeetConferenceOptions defaultOptions
            = new JitsiMeetConferenceOptions.Builder()
         //   .setServerURL(buildURL("http://192.168.11.109:8000"))
            .setServerURL(buildURL("https://meet.jit.si"))
            .setFeatureFlag("welcomepage.enabled", true)
            .setFeatureFlag("server-url-change.enabled", !configurationByRestrictions)
            .build();
        JitsiMeet.setDefaultConferenceOptions(defaultOptions);
    }

    private void resolveRestrictions() {
        RestrictionsManager manager =
            (RestrictionsManager) getSystemService(Context.RESTRICTIONS_SERVICE);
        Bundle restrictions = manager.getApplicationRestrictions();
        Collection<RestrictionEntry> entries = manager.getManifestRestrictions(
            getApplicationContext().getPackageName());
        for (RestrictionEntry restrictionEntry : entries) {
            String key = restrictionEntry.getKey();
            if (RESTRICTION_SERVER_URL.equals(key)) {
                // If restrictions are passed to the application.
                if (restrictions != null &&
                    restrictions.containsKey(RESTRICTION_SERVER_URL)) {
                    defaultURL = restrictions.getString(RESTRICTION_SERVER_URL);
                    configurationByRestrictions = true;
                // Otherwise use default URL from app-restrictions.xml.
                } else {
                    defaultURL = restrictionEntry.getSelectedString();
                    configurationByRestrictions = false;
                }
            }
        }
    }

    // Activity lifecycle method overrides
    //

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == OVERLAY_PERMISSION_REQUEST_CODE) {
            if (Settings.canDrawOverlays(this)) {
                initialize();
                return;
            }

            throw new RuntimeException("Overlay permission is required when running in Debug mode.");
        }

        super.onActivityResult(requestCode, resultCode, data);
    }

    // ReactAndroid/src/main/java/com/facebook/react/ReactActivity.java
    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (BuildConfig.DEBUG && keyCode == KeyEvent.KEYCODE_MENU) {
            JitsiMeet.showDevOptions();
            return true;
        }

        return super.onKeyUp(keyCode, event);
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode);

        Log.d(TAG, "Is in picture-in-picture mode: " + isInPictureInPictureMode);
    }
    private @Nullable URL buildURL(String urlStr) {
        try {
            return new URL(urlStr);
        } catch (Exception e) {
            return null;
        }
    }
    private void addDrawingViewToRoot() {
        if (drawingView == null) {
            drawingView = new DrawingView(this);
            drawingView.setBackgroundColor(Color.TRANSPARENT);

            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            );

            FrameLayout rootView = (FrameLayout) getWindow().getDecorView().getRootView();
            rootView.addView(drawingView, params);

            isDrawingEnabled = true;
        } else {
            drawingView.setDrawingEnabled(true);
            isDrawingEnabled = true;
        }
    }

    private void removeDrawingViewFromRoot() {
        if (drawingView != null) {
            drawingView.setDrawingEnabled(false);
            drawingView.setBackgroundColor(Color.TRANSPARENT);
            drawingView.clearDrawing();
            isDrawingEnabled = false;
        }
    }
    private void addDrawButton() {
        drawButton = new Button(this);
        drawButton.setText("✏️ Draw");
        drawButton.setBackgroundColor(Color.BLACK);
        drawButton.setTextColor(Color.WHITE);

        drawButton.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(this)) {
                if (isDrawingEnabled) {
                    removeDrawingViewFromRoot();

                    removeDrawingToolbar();
                    drawButton.setText("✏️ Draw");
                    Toast.makeText(this, "Drawing disabled", Toast.LENGTH_SHORT).show();
                } else {
                    addDrawingViewToRoot();
                    drawingView.setBackgroundColor(Color.TRANSPARENT);
                    drawButton.setText("❌ Close");
                    addDrawingToolbar();
                    Toast.makeText(this, "Drawing enabled", Toast.LENGTH_SHORT).show();
                }
            } else {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
                startActivityForResult(intent, OVERLAY_PERMISSION_REQUEST_CODE);
            }
        });

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        params.gravity = Gravity.TOP | Gravity.END;
        params.setMargins(16, 200, 16, 0); // adjust top margin if needed

        runOnUiThread(() -> {
            FrameLayout rootView = (FrameLayout) getWindow().getDecorView().getRootView();
            rootView.addView(drawButton, params);
        });
    }
    private void removeDrawingToolbar() {
        if (drawingToolbar != null) {
            FrameLayout rootView = (FrameLayout) getWindow().getDecorView().getRootView();
            rootView.removeView(drawingToolbar);
            drawingToolbar = null;
        }
    }
    private void addDrawingToolbar() {
        if (drawingToolbar != null) return;

        drawingToolbar = new LinearLayout(this);
        drawingToolbar.setOrientation(LinearLayout.HORIZONTAL);
        drawingToolbar.setBackgroundColor(Color.parseColor("#CC000000")); // semi-transparent black

        // Color picker button
        Button redButton = new Button(this);
        redButton.setText("🔴");
        redButton.setOnClickListener(v -> drawingView.setPaintColor(Color.RED));
        drawingToolbar.addView(redButton);

        Button blueButton = new Button(this);
        blueButton.setText("🔵");
        blueButton.setOnClickListener(v -> drawingView.setPaintColor(Color.BLUE));
        drawingToolbar.addView(blueButton);

        Button greenButton = new Button(this);
        greenButton.setText("🟢");
        greenButton.setOnClickListener(v -> drawingView.setPaintColor(Color.GREEN));
        drawingToolbar.addView(greenButton);

        // Stroke width button
        Button thinBtn = new Button(this);
        thinBtn.setText("Thin");
        thinBtn.setOnClickListener(v -> drawingView.setStrokeWidth(5));
        drawingToolbar.addView(thinBtn);

        Button thickBtn = new Button(this);
        thickBtn.setText("Thick");
        thickBtn.setOnClickListener(v -> drawingView.setStrokeWidth(15));
        drawingToolbar.addView(thickBtn);

        // Eraser button (just white color)
        Button eraseBtn = new Button(this);
        eraseBtn.setText("🧽");
        eraseBtn.setOnClickListener(v -> drawingView.setPaintColor(Color.WHITE));
        drawingToolbar.addView(eraseBtn);

        // Clear button
        Button clearBtn = new Button(this);
        clearBtn.setText("🗑️");
        clearBtn.setOnClickListener(v -> drawingView.clearDrawing());
        drawingToolbar.addView(clearBtn);


        FrameLayout.LayoutParams toolbarParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        toolbarParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        toolbarParams.setMargins(16, 0, 16, 100); // adjust bottom margin

        runOnUiThread(() -> {
            FrameLayout rootView = (FrameLayout) getWindow().getDecorView().getRootView();
            rootView.addView(drawingToolbar, toolbarParams);
        });

    }

    @Override
    public void onResume() {
        super.onResume();
        LocalBroadcastManager.getInstance(this).registerReceiver(
            meetingJoinedReceiver,
            new IntentFilter("org.jitsi.meet.CONFERENCE_JOINED")
        );
    }

    @Override
    public void onPause() {
        super.onPause();
        LocalBroadcastManager.getInstance(this).unregisterReceiver(meetingJoinedReceiver);
    }
    private final BroadcastReceiver meetingJoinedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            Log.d("JitsiDraw", "Conference joined. Adding draw button.");
            addDrawButton();
        }
    };
}
