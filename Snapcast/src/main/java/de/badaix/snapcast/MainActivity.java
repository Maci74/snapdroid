/*
 *     This file is part of snapcast
 *     Copyright (C) 2014-2018  Johannes Pohl
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package de.badaix.snapcast;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import de.badaix.snapcast.control.RemoteControl;
import de.badaix.snapcast.control.json.Client;
import de.badaix.snapcast.control.json.Group;
import de.badaix.snapcast.control.json.ServerStatus;
import de.badaix.snapcast.control.json.Stream;
import de.badaix.snapcast.control.json.Volume;
import de.badaix.snapcast.utils.NsdHelper;
import de.badaix.snapcast.utils.Settings;

public class MainActivity extends AppCompatActivity implements RemoteControl.RemoteControlListener,
        SnapclientService.SnapclientListener, NsdHelper.NsdHelperListener {

    private static final String TAG = "Main";
    private static final String SERVICE_NAME = "Snapcast";
    private static final long RECONNECT_DELAY_MS = 5000;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable reconnectRunnable = () -> {
        if (!activityStarted || TextUtils.isEmpty(host)) {
            return;
        }
        startRemoteControl();
        ensureSnapclientRunning();
    };

    private String host = "";
    private String serverName = "KodiM";
    private String localClientId = "";
    private int streamPort = 1704;
    private int controlPort = 1705;
    private RemoteControl remoteControl;
    private ServerStatus serverStatus = new ServerStatus();
    private Client localClient;
    private SnapclientService snapclientService;
    private boolean bound;
    private boolean activityStarted;
    private boolean serviceStartRequested;
    private boolean remoteConnectRequested;

    private TextView clientNameView;
    private ImageButton renameButton;
    private FrameLayout muteButton;
    private ImageView muteIcon;
    private TextView audioStatusView;
    private TextView serverNameView;

    private final ActivityResultLauncher<String> requestPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (!isGranted) {
                    Toast.makeText(this, R.string.notification_permission_denied, Toast.LENGTH_LONG).show();
                }
            });

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName componentName, IBinder service) {
            SnapclientService.LocalBinder binder = (SnapclientService.LocalBinder) service;
            snapclientService = binder.getService();
            snapclientService.setListener(MainActivity.this);
            bound = true;
            ensureSnapclientRunning();
            renderState();
        }

        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            bound = false;
            snapclientService = null;
            serviceStartRequested = false;
            renderState();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        Window window = getWindow();
        int backgroundColor = ContextCompat.getColor(this, R.color.kodim_background);
        window.setStatusBarColor(backgroundColor);
        window.setNavigationBarColor(backgroundColor);

        clientNameView = findViewById(R.id.local_client_name);
        renameButton = findViewById(R.id.rename_client_button);
        muteButton = findViewById(R.id.mute_button);
        muteIcon = findViewById(R.id.mute_icon);
        audioStatusView = findViewById(R.id.audio_status);
        serverNameView = findViewById(R.id.server_name);

        localClientId = SnapclientService.getUniqueId(getApplicationContext());
        muteButton.setOnClickListener(view -> toggleMute());
        renameButton.setOnClickListener(view -> showRenameDialog());
        findViewById(R.id.settings_button).setOnClickListener(view -> showSettingsDialog());

        askNotificationPermission();
        renderState();
    }

    @Override
    protected void onStart() {
        super.onStart();
        activityStarted = true;

        Settings settings = Settings.getInstance(this);
        serverName = settings.getServerName();
        host = settings.getHost();
        streamPort = settings.getStreamPort();
        controlPort = settings.getControlPort();
        serverNameView.setText(serverName);

        if (TextUtils.isEmpty(host)) {
            NsdHelper.getInstance(this).startListening("_snapcast._tcp.", SERVICE_NAME, this);
        } else {
            startRemoteControl();
        }

        Intent serviceIntent = new Intent(this, SnapclientService.class);
        bound = bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);
        renderState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        startRemoteControl();
        ensureSnapclientRunning();
    }

    @Override
    protected void onStop() {
        activityStarted = false;
        mainHandler.removeCallbacks(reconnectRunnable);
        NsdHelper.getInstance(this).stopListening();
        if (bound) {
            snapclientService.setListener(null);
            unbindService(serviceConnection);
            bound = false;
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        stopRemoteControl();
        mainHandler.removeCallbacks(reconnectRunnable);
        super.onDestroy();
    }

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    private void showSettingsDialog() {
        ServerDialogFragment dialog = new ServerDialogFragment();
        dialog.setSettings(serverName, host, streamPort, controlPort, Settings.getInstance(this).isAutostart());
        dialog.setListener(new ServerDialogFragment.ServerDialogListener() {
            @Override
            public void onSettingsChanged(String newServerName, String newHost, int newStreamPort, int newControlPort) {
                applyServerSettings(newServerName, newHost, newStreamPort, newControlPort);
            }

            @Override
            public void onAutoStartChanged(boolean autoStart) {
                Settings.getInstance(MainActivity.this).setAutostart(autoStart);
            }
        });
        dialog.show(getSupportFragmentManager(), "serverSettings");
    }

    private void applyServerSettings(String newServerName, String newHost, int newStreamPort, int newControlPort) {
        boolean streamTargetChanged = !host.equals(newHost) || streamPort != newStreamPort;
        boolean controlTargetChanged = !host.equals(newHost) || controlPort != newControlPort;

        serverName = newServerName;
        host = newHost;
        streamPort = newStreamPort;
        controlPort = newControlPort;
        Settings.getInstance(this).setServerName(serverName);
        Settings.getInstance(this).setHost(host, streamPort, controlPort);
        serverNameView.setText(serverName);

        if (controlTargetChanged) {
            stopRemoteControl();
            remoteControl = null;
        }
        boolean restartPlayer = streamTargetChanged && bound && snapclientService != null
                && (snapclientService.isRunning() || serviceStartRequested);
        if (restartPlayer) {
            snapclientService.stopPlayer();
            serviceStartRequested = false;
        }

        startRemoteControl();
        if (restartPlayer) {
            mainHandler.post(this::ensureSnapclientRunning);
        } else {
            ensureSnapclientRunning();
        }
        renderState();
    }

    private void showRenameDialog() {
        if (!isLocalClientConnected()) {
            return;
        }

        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setText(localClient.getConfig().getName());

        new AlertDialog.Builder(this)
                .setTitle(R.string.rename_client)
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    String newName = input.getText().toString().trim();
                    if (remoteControl != null && remoteControl.isConnected() && localClient != null) {
                        remoteControl.setName(localClient, newName);
                    }
                })
                .show();
    }

    private void toggleMute() {
        if (!isLocalClientConnected() || remoteControl == null) {
            return;
        }

        Volume volume = localClient.getConfig().getVolume();
        boolean muted = !volume.isMuted();
        remoteControl.setVolume(localClient, volume.getPercent(), muted);
        volume.setMuted(muted);
        renderState();
    }

    private boolean isLocalClientConnected() {
        return bound && snapclientService != null && snapclientService.isRunning()
                && remoteControl != null && remoteControl.isConnected()
                && localClient != null && localClient.isConnected();
    }

    private void renderState() {
        if (clientNameView == null) {
            return;
        }

        boolean connected = isLocalClientConnected();
        boolean muted = connected && localClient.getConfig().getVolume().isMuted();
        clientNameView.setText(localClient == null
                ? getString(R.string.client_not_connected)
                : localClient.getVisibleName());
        renameButton.setVisibility(connected ? View.VISIBLE : View.GONE);
        muteButton.setEnabled(connected);

        int buttonColor = ContextCompat.getColor(this, connected && !muted
                ? R.color.kodim_button_active
                : R.color.kodim_button_inactive);
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(buttonColor);
        muteButton.setBackground(background);
        muteIcon.setImageResource(connected && !muted
                ? R.drawable.kodim_volume_up
                : R.drawable.kodim_volume_off);

        if (!connected) {
            audioStatusView.setText(R.string.audio_disconnected);
        } else if (muted) {
            audioStatusView.setText(R.string.audio_muted);
        } else {
            audioStatusView.setText(R.string.audio_unmuted);
        }
        serverNameView.setText(serverName);
    }

    private void startRemoteControl() {
        if (!activityStarted || TextUtils.isEmpty(host)) {
            return;
        }
        if (remoteControl == null) {
            remoteControl = new RemoteControl(this);
        }
        if (remoteControl.isConnected() || remoteConnectRequested) {
            return;
        }
        remoteConnectRequested = true;
        remoteControl.connect(host, controlPort);
    }

    private void stopRemoteControl() {
        if (remoteControl != null) {
            remoteControl.disconnect();
        }
        remoteConnectRequested = false;
    }

    private void ensureSnapclientRunning() {
        if (!bound || snapclientService == null || TextUtils.isEmpty(host)
                || snapclientService.isRunning() || serviceStartRequested) {
            return;
        }

        Intent intent = new Intent(this, SnapclientService.class);
        intent.setAction(SnapclientService.ACTION_START);
        intent.putExtra(SnapclientService.EXTRA_HOST, host);
        intent.putExtra(SnapclientService.EXTRA_PORT, streamPort);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
        serviceStartRequested = true;
    }

    private void scheduleReconnect() {
        if (activityStarted && !TextUtils.isEmpty(host)) {
            mainHandler.removeCallbacks(reconnectRunnable);
            mainHandler.postDelayed(reconnectRunnable, RECONNECT_DELAY_MS);
        }
    }

    private void postToUi(Runnable action) {
        if (!isFinishing()) {
            runOnUiThread(action);
        }
    }

    @Override
    public void onResolved(NsdHelper nsdHelper, NsdServiceInfo serviceInfo) {
        String resolvedHost = serviceInfo.getHost().getCanonicalHostName();
        postToUi(() -> applyServerSettings(serverName, resolvedHost, serviceInfo.getPort(), serviceInfo.getPort() + 1));
        NsdHelper.getInstance(this).stopListening();
    }

    @Override
    public void onConnecting(RemoteControl remoteControl) {
        Log.d(TAG, "Connecting to Snapserver");
    }

    @Override
    public void onConnected(RemoteControl remoteControl) {
        if (remoteControl == this.remoteControl) {
            remoteConnectRequested = true;
            remoteControl.getServerStatus();
        }
    }

    @Override
    public void onDisconnected(RemoteControl remoteControl, Exception exception) {
        if (remoteControl != this.remoteControl) {
            return;
        }
        remoteConnectRequested = false;
        if (exception != null) {
            Log.w(TAG, "Snapserver connection lost", exception);
        }
        postToUi(() -> {
            if (localClient != null) {
                localClient.setConnected(false);
            }
            renderState();
            scheduleReconnect();
        });
    }

    @Override
    public void onConnect(Client client) {
        if (client == null || !localClientId.equals(client.getId())) {
            return;
        }
        postToUi(() -> {
            client.setConnected(true);
            localClient = client;
            if (serverStatus != null) {
                serverStatus.updateClient(client);
            }
            renderState();
        });
    }

    @Override
    public void onDisconnect(String clientId) {
        if (!localClientId.equals(clientId)) {
            return;
        }
        postToUi(() -> {
            if (localClient != null) {
                localClient.setConnected(false);
            }
            renderState();
        });
    }

    @Override
    public void onUpdate(Client client) {
        if (client == null || !localClientId.equals(client.getId())) {
            return;
        }
        postToUi(() -> {
            localClient = client;
            renderState();
        });
    }

    @Override
    public void onVolumeChanged(RemoteControl.RPCEvent event, String clientId, Volume volume) {
        if (event == RemoteControl.RPCEvent.response || !localClientId.equals(clientId)) {
            return;
        }
        postToUi(() -> {
            if (localClient != null) {
                localClient.setVolume(volume);
                renderState();
            }
        });
    }

    @Override
    public void onNameChanged(RemoteControl.RPCEvent event, String clientId, String name) {
        if (!localClientId.equals(clientId)) {
            return;
        }
        postToUi(() -> {
            if (localClient != null) {
                localClient.setName(name);
                renderState();
            }
        });
    }

    @Override
    public void onLatencyChanged(RemoteControl.RPCEvent event, String clientId, long latency) {
    }

    @Override
    public void onUpdate(Group group) {
        if (group == null) {
            return;
        }
        Client client = group.getClient(localClientId);
        if (client != null) {
            onUpdate(client);
        }
    }

    @Override
    public void onMute(RemoteControl.RPCEvent event, String groupId, boolean mute) {
    }

    @Override
    public void onStreamChanged(RemoteControl.RPCEvent event, String groupId, String streamId) {
    }

    @Override
    public void onUpdate(ServerStatus server) {
        postToUi(() -> {
            serverStatus = server;
            localClient = server == null ? null : server.getClient(localClientId);
            renderState();
        });
    }

    @Override
    public void onUpdate(String streamId, Stream stream) {
    }

    @Override
    public void onBatchStart() {
    }

    @Override
    public void onBatchEnd() {
    }

    @Override
    public void onPlayerStart(SnapclientService service) {
        postToUi(() -> {
            serviceStartRequested = false;
            renderState();
        });
    }

    @Override
    public void onPlayerStop(SnapclientService service) {
        postToUi(() -> {
            serviceStartRequested = false;
            renderState();
        });
    }

    @Override
    public void onLog(SnapclientService service, String timestamp, String logClass, String tag, String message) {
        Log.d(TAG, "[" + logClass + "] (" + tag + ") " + message);
    }

    @Override
    public void onError(SnapclientService service, String message, Exception exception) {
        Log.e(TAG, message, exception);
        postToUi(() -> {
            serviceStartRequested = false;
            renderState();
            scheduleReconnect();
        });
    }
}
