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

import android.app.Dialog;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

public class ServerDialogFragment extends DialogFragment {

    private EditText editServerName;
    private EditText editHost;
    private EditText editStreamPort;
    private EditText editControlPort;
    private CheckBox checkBoxAutoStart;
    private String serverName = "KodiM";
    private String host = "";
    private int streamPort = 1704;
    private int controlPort = 1705;
    private boolean autoStart;
    private ServerDialogListener listener;

    public void setListener(ServerDialogListener listener) {
        this.listener = listener;
    }

    public void setSettings(String serverName, String host, int streamPort, int controlPort, boolean autoStart) {
        this.serverName = serverName;
        this.host = host;
        this.streamPort = streamPort;
        this.controlPort = controlPort;
        this.autoStart = autoStart;
    }

    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_server, null);
        editServerName = view.findViewById(R.id.server_name);
        editHost = view.findViewById(R.id.host);
        editStreamPort = view.findViewById(R.id.stream_port);
        editControlPort = view.findViewById(R.id.control_port);
        checkBoxAutoStart = view.findViewById(R.id.checkBoxAutoStart);

        editServerName.setText(serverName);
        editHost.setText(host);
        editStreamPort.setText(Integer.toString(streamPort));
        editControlPort.setText(Integer.toString(controlPort));
        checkBoxAutoStart.setChecked(autoStart);

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.settings)
                .setView(view)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> saveSettings(dialog)));
        return dialog;
    }

    private void saveSettings(AlertDialog dialog) {
        String newName = editServerName.getText().toString().trim();
        String newHost = editHost.getText().toString().trim();
        int newStreamPort = parsePort(editStreamPort);
        int newControlPort = parsePort(editControlPort);
        if (TextUtils.isEmpty(newName) || TextUtils.isEmpty(newHost) || newStreamPort < 1 || newStreamPort > 65535
                || newControlPort < 1 || newControlPort > 65535) {
            Toast.makeText(requireContext(), R.string.invalid_server_settings, Toast.LENGTH_SHORT).show();
            return;
        }
        if (listener != null) {
            listener.onSettingsChanged(newName, newHost, newStreamPort, newControlPort);
            listener.onAutoStartChanged(checkBoxAutoStart.isChecked());
        }
        dialog.dismiss();
    }

    private int parsePort(EditText editText) {
        try {
            return Integer.parseInt(editText.getText().toString().trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public interface ServerDialogListener {
        void onSettingsChanged(String serverName, String host, int streamPort, int controlPort);

        void onAutoStartChanged(boolean autoStart);
    }
}
