package com.example.magnetometer;

import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class Rm3100MenuActivity extends BaseActivity {

    public static final String EXTRA_RM3100_PROTOCOL = "com.example.magnetometer.EXTRA_RM3100_PROTOCOL";
    public static final String EXTRA_RM3100_MODE = "com.example.magnetometer.EXTRA_RM3100_MODE";

    private TextView txtTitle;
    private TextView txtSubtitle;
    private TextView txtComingSoon;

    private LinearLayout btnProtocol1;
    private LinearLayout btnProtocol2;
    private LinearLayout btnProtocol3;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_rm3100_menu);

        initViews();
        setupClickListeners();
    }

    private void initViews() {
        txtTitle = findViewById(R.id.txtRmTitle);
        txtSubtitle = findViewById(R.id.txtRmSubtitle);
        txtComingSoon = findViewById(R.id.txtComingSoon);

        btnProtocol1 = findViewById(R.id.btnProtocol1);
        btnProtocol2 = findViewById(R.id.btnProtocol2);
        btnProtocol3 = findViewById(R.id.btnProtocol3);
    }

    private void setupClickListeners() {
        if (btnProtocol1 != null) {
            btnProtocol1.setOnClickListener(v -> openProtocolScreen(1));
        }

        if (btnProtocol2 != null) {
            btnProtocol2.setOnClickListener(v -> openProtocolScreen(2));
        }

        if (btnProtocol3 != null) {
            btnProtocol3.setOnClickListener(v -> openProtocolScreen(3));
        }
    }

    private void openProtocolScreen(int protocolNo) {
        Toast.makeText(
                this,
                getString(R.string.rm3100_protocol_selected, protocolNo),
                Toast.LENGTH_SHORT
        ).show();

        Intent intent = new Intent(this, LiveScanActivity.class);
        intent.putExtra(EXTRA_RM3100_PROTOCOL, protocolNo);
        intent.putExtra(EXTRA_RM3100_MODE, true);
        startActivity(intent);
    }
}