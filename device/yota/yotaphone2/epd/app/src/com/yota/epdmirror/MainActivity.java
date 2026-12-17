package com.yota.epdmirror;

import android.app.Activity;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Bundle;
import android.widget.Switch;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private static final String SOCKET_NAME = "epd_mirror";

    private Switch mMirrorSwitch;
    private TextView mStatus;
    private boolean mUpdatingSwitch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        mMirrorSwitch = findViewById(R.id.switch_mirror);
        mStatus = findViewById(R.id.status);

        mMirrorSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (mUpdatingSwitch) {
                return;
            }
            sendCommand(isChecked ? "on" : "off");
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        sendCommand("status");
    }

    private void sendCommand(final String command) {
        new Thread(() -> {
            final String reply = request(command);
            runOnUiThread(() -> showReply(reply));
        }, "epd-mirror-cmd").start();
    }

    private static String request(String command) {
        try (LocalSocket socket = new LocalSocket()) {
            socket.connect(new LocalSocketAddress(SOCKET_NAME,
                    LocalSocketAddress.Namespace.ABSTRACT));
            OutputStream out = socket.getOutputStream();
            out.write((command + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(),
                            StandardCharsets.UTF_8));
            String line = reader.readLine();
            return line == null ? "" : line.trim();
        } catch (Exception e) {
            return "error " + e.getMessage();
        }
    }

    private void showReply(String reply) {
        if ("on".equals(reply) || "off".equals(reply)) {
            mUpdatingSwitch = true;
            mMirrorSwitch.setChecked("on".equals(reply));
            mUpdatingSwitch = false;
            mStatus.setText("on".equals(reply)
                    ? getString(R.string.state_on)
                    : getString(R.string.state_off));
        } else {
            mStatus.setText(getString(R.string.state_error) +
                    (reply.isEmpty() ? "" : " (" + reply + ")"));
        }
    }
}
