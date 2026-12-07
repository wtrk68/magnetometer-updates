package com.example.magnetometer;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.UUID;

@SuppressLint("MissingPermission")
public class BluetoothLeService {

    private static final String TAG = "BLE_SERVICE";

    public enum ConnectionState {
        DISCONNECTED,
        CONNECTING,
        DISCOVERING_SERVICES,
        ENABLING_NOTIFICATIONS,
        REQUESTING_MTU,
        READY,
        RECONNECTING,
        ERROR
    }

    public static class StatusSnapshot {
        public final ConnectionState state;
        public final String message;

        public StatusSnapshot(ConnectionState state, String message) {
            this.state = state;
            this.message = message;
        }
    }

    public interface DataCallback {
        void onDataReceived(String line);
        void onStateChanged(StatusSnapshot snapshot);
    }

    public static final UUID UART_SERVICE_UUID =
            UUID.fromString("569a0003-b87f-490c-92cb-11ba5ea5167c");
    public static final UUID TX_CHAR_UUID =
            UUID.fromString("569a2000-b87f-490c-92cb-11ba5ea5167c");
    public static final UUID RX_CHAR_UUID =
            UUID.fromString("569a2001-b87f-490c-92cb-11ba5ea5167c");

    public static final UUID CLIENT_CHARACTERISTIC_CONFIG =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private static final long CONNECT_TIMEOUT_MS = 12000L;
    private static final long RECONNECT_BASE_DELAY_MS = 1500L;
    private static final int MAX_RECONNECT_ATTEMPTS = 5;
    private static final int DESIRED_MTU = 247;

    private static final long WRITE_TIMEOUT_MS = 2500L;
    private static final int MAX_WRITE_RETRY = 1;

    private final Context context;
    private final BluetoothAdapter bluetoothAdapter;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private BluetoothGatt bluetoothGatt;
    private DataCallback currentCallback;

    private boolean manualDisconnectRequested = false;
    private boolean autoReconnectEnabled = true;
    private boolean notificationsReady = false;
    private boolean isDisconnecting = false;

    private String lastDeviceAddress = null;
    private int reconnectAttempts = 0;
    private int negotiatedMtu = 23;

    private StatusSnapshot lastSnapshot =
            new StatusSnapshot(ConnectionState.DISCONNECTED, "Disconnected");

    private final Queue<BleOperation> operationQueue = new ArrayDeque<>();
    private BleOperation pendingOperation = null;

    public BluetoothLeService(Context context, DataCallback callback) {
        this.context = context.getApplicationContext();
        this.currentCallback = callback;

        BluetoothManager manager =
                (BluetoothManager) this.context.getSystemService(Context.BLUETOOTH_SERVICE);
        this.bluetoothAdapter = (manager != null) ? manager.getAdapter() : null;
    }

    public void setCallback(DataCallback callback) {
        this.currentCallback = callback;
    }

    public StatusSnapshot getLastSnapshot() {
        return lastSnapshot;
    }

    public boolean isConnected() {
        return lastSnapshot.state == ConnectionState.READY;
    }

    public boolean isConnectingLikeState() {
        return lastSnapshot.state == ConnectionState.CONNECTING
                || lastSnapshot.state == ConnectionState.DISCOVERING_SERVICES
                || lastSnapshot.state == ConnectionState.ENABLING_NOTIFICATIONS
                || lastSnapshot.state == ConnectionState.REQUESTING_MTU
                || lastSnapshot.state == ConnectionState.RECONNECTING;
    }

    public boolean isNotificationsReady() {
        return notificationsReady;
    }

    public int getNegotiatedMtu() {
        return negotiatedMtu;
    }

    public void setAutoReconnectEnabled(boolean enabled) {
        this.autoReconnectEnabled = enabled;
    }

    public synchronized void connect(String address) {
        internalConnect(address, true, false);
    }

    private synchronized void internalConnect(String address,
                                              boolean resetReconnectCounter,
                                              boolean isReconnect) {
        if (bluetoothAdapter == null || address == null || address.trim().isEmpty()) {
            updateState(ConnectionState.ERROR, "Bluetooth not ready");
            return;
        }

        try {
            BluetoothDevice device = bluetoothAdapter.getRemoteDevice(address);

            cancelConnectTimeout();
            cancelReconnect();
            clearOperationState();
            closeCurrentGatt();

            manualDisconnectRequested = false;
            notificationsReady = false;
            isDisconnecting = false;
            negotiatedMtu = 23;
            lastDeviceAddress = address;

            if (resetReconnectCounter) {
                reconnectAttempts = 0;
            }

            updateState(
                    isReconnect ? ConnectionState.RECONNECTING : ConnectionState.CONNECTING,
                    isReconnect ? "Reconnecting..." : "Connecting..."
            );

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                bluetoothGatt = device.connectGatt(
                        context,
                        false,
                        gattCallback,
                        BluetoothDevice.TRANSPORT_LE
                );
            } else {
                bluetoothGatt = device.connectGatt(
                        context,
                        false,
                        gattCallback
                );
            }

            scheduleConnectTimeout();

        } catch (IllegalArgumentException e) {
            Log.e(TAG, "Invalid address", e);
            updateState(ConnectionState.ERROR, "Invalid device address");
        } catch (Exception e) {
            Log.e(TAG, "Connect error", e);
            updateState(ConnectionState.ERROR, "Connection error");
            scheduleReconnectIfNeeded("connect exception");
        }
    }

    public synchronized void sendData(String data) {
        if (bluetoothGatt == null || !isConnected() || !notificationsReady) {
            Log.w(TAG, "sendData: not ready, data=" + data
                    + ", connected=" + isConnected()
                    + ", notificationsReady=" + notificationsReady);
            return;
        }

        BluetoothGattService service = bluetoothGatt.getService(UART_SERVICE_UUID);
        if (service == null) {
            Log.w(TAG, "UART service not found");
            updateState(ConnectionState.ERROR, "UART service not found");
            return;
        }

        BluetoothGattCharacteristic rxChar = service.getCharacteristic(RX_CHAR_UUID);
        if (rxChar == null) {
            Log.w(TAG, "RX characteristic not found");
            updateState(ConnectionState.ERROR, "RX characteristic not found");
            return;
        }

        byte[] encoded = Base64.encode(
                data.getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP
        );

        Log.d(TAG, "TX command=[" + data + "], base64=["
                + new String(encoded, StandardCharsets.UTF_8) + "]"
                + ", charUuid=" + rxChar.getUuid());

        enqueueOperation(BleOperation.forCharacteristicWrite(
                rxChar,
                encoded,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        ));
    }

    public synchronized void disconnect() {
        manualDisconnectRequested = true;
        cancelConnectTimeout();
        cancelReconnect();

        if (bluetoothGatt == null) {
            notificationsReady = false;
            isDisconnecting = false;
            clearOperationState();
            updateState(ConnectionState.DISCONNECTED, "Disconnected");
            return;
        }

        if (isDisconnecting) {
            return;
        }

        isDisconnecting = true;
        clearOperationState();

        try {
            bluetoothGatt.disconnect();
        } catch (Exception e) {
            Log.e(TAG, "Disconnect error", e);
            forceCloseGatt(ConnectionState.DISCONNECTED, "Disconnected");
        }
    }

    public synchronized void close() {
        manualDisconnectRequested = true;
        cancelConnectTimeout();
        cancelReconnect();
        clearOperationState();
        closeCurrentGatt();

        notificationsReady = false;
        isDisconnecting = false;
        negotiatedMtu = 23;

        updateState(ConnectionState.DISCONNECTED, "Disconnected");
    }

    private final Runnable connectTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            synchronized (BluetoothLeService.this) {
                if (isConnectingLikeState()) {
                    Log.w(TAG, "Connection timeout");
                    forceCloseGatt(ConnectionState.ERROR, "Connection timeout");
                    scheduleReconnectIfNeeded("timeout");
                }
            }
        }
    };

    private final Runnable reconnectRunnable = new Runnable() {
        @Override
        public void run() {
            synchronized (BluetoothLeService.this) {
                if (!autoReconnectEnabled || manualDisconnectRequested) {
                    return;
                }

                if (lastDeviceAddress == null || lastDeviceAddress.trim().isEmpty()) {
                    return;
                }

                internalConnect(lastDeviceAddress, false, true);
            }
        }
    };

    private final Runnable writeTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            synchronized (BluetoothLeService.this) {
                if (pendingOperation != null
                        && pendingOperation.type == OperationType.CHARACTERISTIC_WRITE) {

                    BleOperation op = pendingOperation;
                    pendingOperation = null;

                    if (op.retryCount < MAX_WRITE_RETRY) {
                        op.retryCount++;
                        operationQueue.offer(op);
                        emitTransientMessage("Write retry...");
                    } else {
                        updateState(ConnectionState.ERROR, "Write timeout");
                    }

                    doNextOperation();
                }
            }
        }
    };

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {

        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            Log.d(TAG, "onConnectionStateChange status=" + status + " newState=" + newState);

            if (status != BluetoothGatt.GATT_SUCCESS) {
                cancelConnectTimeout();
                notificationsReady = false;
                clearOperationState();

                try {
                    gatt.close();
                } catch (Exception ignored) {
                }

                if (gatt == bluetoothGatt) {
                    bluetoothGatt = null;
                }

                updateState(ConnectionState.ERROR, "Connection failed: " + status);
                scheduleReconnectIfNeeded("gatt status=" + status);
                return;
            }

            if (newState == BluetoothProfile.STATE_CONNECTED) {
                cancelConnectTimeout();
                notificationsReady = false;
                clearOperationState();
                reconnectAttempts = 0;

                updateState(
                        ConnectionState.DISCOVERING_SERVICES,
                        "Connected, discovering services..."
                );

                boolean started = gatt.discoverServices();
                Log.d(TAG, "discoverServices started=" + started);

                if (!started) {
                    updateState(ConnectionState.ERROR, "Service discovery could not start");
                    scheduleReconnectIfNeeded("discover services start failed");
                }

                return;
            }

            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                cancelConnectTimeout();
                notificationsReady = false;
                clearOperationState();

                try {
                    gatt.close();
                } catch (Exception ignored) {
                }

                if (gatt == bluetoothGatt) {
                    bluetoothGatt = null;
                }

                isDisconnecting = false;
                updateState(ConnectionState.DISCONNECTED, "Disconnected");

                if (!manualDisconnectRequested) {
                    scheduleReconnectIfNeeded("unexpected disconnect");
                }
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            Log.d(TAG, "onServicesDiscovered status=" + status);

            if (status != BluetoothGatt.GATT_SUCCESS) {
                updateState(ConnectionState.ERROR, "Service discovery failed: " + status);
                scheduleReconnectIfNeeded("service discovery failed");
                return;
            }

            BluetoothGattService service = gatt.getService(UART_SERVICE_UUID);
            if (service == null) {
                updateState(ConnectionState.ERROR, "UART service not found");
                scheduleReconnectIfNeeded("uart service missing");
                return;
            }

            BluetoothGattCharacteristic txChar =
                    service.getCharacteristic(TX_CHAR_UUID);

            if (txChar == null) {
                updateState(ConnectionState.ERROR, "TX characteristic not found");
                scheduleReconnectIfNeeded("tx char missing");
                return;
            }

            boolean notifySet = gatt.setCharacteristicNotification(txChar, true);
            Log.d(TAG, "setCharacteristicNotification=" + notifySet);

            if (!notifySet) {
                updateState(
                        ConnectionState.ERROR,
                        "Could not enable local notifications"
                );
                scheduleReconnectIfNeeded("setCharacteristicNotification failed");
                return;
            }

            BluetoothGattDescriptor descriptor =
                    txChar.getDescriptor(CLIENT_CHARACTERISTIC_CONFIG);

            if (descriptor == null) {
                updateState(ConnectionState.ERROR, "CCCD descriptor not found");
                scheduleReconnectIfNeeded("cccd missing");
                return;
            }

            updateState(
                    ConnectionState.ENABLING_NOTIFICATIONS,
                    "Enabling notifications..."
            );

            enqueueOperation(BleOperation.forDescriptorWrite(
                    descriptor,
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            ));
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt gatt,
                                      BluetoothGattDescriptor descriptor,
                                      int status) {
            Log.d(TAG, "onDescriptorWrite status=" + status);

            if (descriptor == null || descriptor.getUuid() == null) {
                updateState(ConnectionState.ERROR, "Invalid notification descriptor");
                scheduleReconnectIfNeeded("descriptor callback invalid");
                signalEndOfOperation(OperationType.DESCRIPTOR_WRITE);
                return;
            }

            if (!CLIENT_CHARACTERISTIC_CONFIG.equals(descriptor.getUuid())) {
                signalEndOfOperation(OperationType.DESCRIPTOR_WRITE);
                return;
            }

            if (status != BluetoothGatt.GATT_SUCCESS) {
                updateState(
                        ConnectionState.ERROR,
                        "Notification setup failed: " + status
                );
                scheduleReconnectIfNeeded("descriptor write failed");
                signalEndOfOperation(OperationType.DESCRIPTOR_WRITE);
                return;
            }

            updateState(ConnectionState.REQUESTING_MTU, "Requesting MTU...");

            boolean mtuRequested = requestMtuIfSupported(gatt, DESIRED_MTU);

            if (!mtuRequested) {
                notificationsReady = true;
                updateState(ConnectionState.READY, "Ready");
            }

            signalEndOfOperation(OperationType.DESCRIPTOR_WRITE);
        }

        @Override
        public void onMtuChanged(BluetoothGatt gatt, int mtu, int status) {
            Log.d(TAG, "onMtuChanged mtu=" + mtu + " status=" + status);

            if (status == BluetoothGatt.GATT_SUCCESS) {
                negotiatedMtu = mtu;
            }

            notificationsReady = true;
            updateState(ConnectionState.READY, "Ready");
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt gatt,
                                          BluetoothGattCharacteristic characteristic,
                                          int status) {
            cancelWriteTimeout();

            Log.d(TAG, "TX write callback: uuid="
                    + (characteristic != null ? characteristic.getUuid() : "null")
                    + ", status=" + status);

            if (status != BluetoothGatt.GATT_SUCCESS) {
                emitTransientMessage("Write failed: " + status);
            }

            signalEndOfOperation(OperationType.CHARACTERISTIC_WRITE);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt,
                                            BluetoothGattCharacteristic characteristic) {
            if (characteristic != null
                    && TX_CHAR_UUID.equals(characteristic.getUuid())) {
                processIncomingData(characteristic.getValue());
            }
        }
    };

    private synchronized void enqueueOperation(BleOperation operation) {
        operationQueue.offer(operation);

        if (pendingOperation == null) {
            doNextOperation();
        }
    }

    private synchronized void doNextOperation() {
        if (pendingOperation != null) {
            return;
        }

        if (bluetoothGatt == null) {
            return;
        }

        if (lastSnapshot.state == ConnectionState.DISCONNECTED
                || lastSnapshot.state == ConnectionState.ERROR) {
            return;
        }

        BleOperation operation = operationQueue.poll();

        if (operation == null) {
            return;
        }

        boolean started = false;

        try {
            switch (operation.type) {
                case DESCRIPTOR_WRITE:
                    pendingOperation = operation;
                    started = writeDescriptorCompat(
                            operation.descriptor,
                            operation.value
                    );
                    break;

                case CHARACTERISTIC_WRITE:
                    pendingOperation = operation;
                    started = writeCharacteristicCompat(
                            operation.characteristic,
                            operation.value,
                            operation.writeType
                    );

                    Log.d(TAG, "TX write start: started=" + started
                            + ", uuid="
                            + (operation.characteristic != null
                            ? operation.characteristic.getUuid() : "null"));

                    if (started) {
                        scheduleWriteTimeout();
                    }
                    break;
            }
        } catch (Exception e) {
            Log.e(TAG, "doNextOperation error", e);
            started = false;
        }

        if (!started) {
            pendingOperation = null;

            if (operation.type == OperationType.DESCRIPTOR_WRITE) {
                updateState(ConnectionState.ERROR, "Notification descriptor write could not start");
                scheduleReconnectIfNeeded("descriptor write start failed");
                return;
            }

            if (operation.type == OperationType.CHARACTERISTIC_WRITE) {
                Log.e(TAG, "TX write could not start for uuid="
                        + (operation.characteristic != null
                        ? operation.characteristic.getUuid() : "null"));
            }

            doNextOperation();
        }
    }

    private synchronized void signalEndOfOperation(OperationType expectedType) {
        if (pendingOperation != null
                && pendingOperation.type == expectedType) {
            pendingOperation = null;
        }

        doNextOperation();
    }

    private boolean writeCharacteristicCompat(BluetoothGattCharacteristic characteristic,
                                              byte[] value,
                                              int writeType) {
        if (bluetoothGatt == null || characteristic == null || value == null) {
            return false;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            int result = bluetoothGatt.writeCharacteristic(
                    characteristic,
                    value,
                    writeType
            );

            return result == BluetoothGatt.GATT_SUCCESS;
        }

        characteristic.setWriteType(writeType);
        characteristic.setValue(value);

        return bluetoothGatt.writeCharacteristic(characteristic);
    }

    private boolean writeDescriptorCompat(BluetoothGattDescriptor descriptor,
                                          byte[] value) {
        if (bluetoothGatt == null || descriptor == null || value == null) {
            return false;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            int result = bluetoothGatt.writeDescriptor(descriptor, value);
            return result == BluetoothGatt.GATT_SUCCESS;
        }

        descriptor.setValue(value);
        return bluetoothGatt.writeDescriptor(descriptor);
    }

    private boolean requestMtuIfSupported(BluetoothGatt gatt, int mtu) {
        if (gatt == null) {
            return false;
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return false;
        }

        try {
            return gatt.requestMtu(mtu);
        } catch (Exception e) {
            Log.w(TAG, "requestMtu failed", e);
            return false;
        }
    }

    private void processIncomingData(byte[] data) {
        if (data == null || data.length == 0) {
            return;
        }

        String rawFull = new String(data, StandardCharsets.UTF_8);
        String raw = rawFull.trim();
        String finalData = raw;

        Log.d(TAG, "BLE RAW RX=[" + rawFull + "]");

        try {
            byte[] decoded = Base64.decode(raw, Base64.DEFAULT);
            String decodedStr =
                    new String(decoded, StandardCharsets.UTF_8).trim();

            Log.d(TAG, "BLE BASE64 DECODED=[" + decodedStr + "]");

            if (looksLikeSensorPayload(decodedStr)) {
                finalData = decodedStr;
            }
        } catch (IllegalArgumentException ignored) {
            Log.d(TAG, "BLE RX is not Base64");
        }

        Log.d(TAG, "BLE FINAL RX=[" + finalData + "]");

        if (currentCallback != null) {
            currentCallback.onDataReceived(finalData);
        }
    }

    private boolean looksLikeSensorPayload(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }

        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);

            boolean ok = (c >= '0' && c <= '9')
                    || c == ','
                    || c == '.'
                    || c == '-';

            if (!ok) {
                return false;
            }
        }

        return true;
    }

    private void scheduleConnectTimeout() {
        cancelConnectTimeout();
        mainHandler.postDelayed(connectTimeoutRunnable, CONNECT_TIMEOUT_MS);
    }

    private void cancelConnectTimeout() {
        mainHandler.removeCallbacks(connectTimeoutRunnable);
    }

    private void scheduleWriteTimeout() {
        cancelWriteTimeout();
        mainHandler.postDelayed(writeTimeoutRunnable, WRITE_TIMEOUT_MS);
    }

    private void cancelWriteTimeout() {
        mainHandler.removeCallbacks(writeTimeoutRunnable);
    }

    private void cancelReconnect() {
        mainHandler.removeCallbacks(reconnectRunnable);
    }

    private synchronized void scheduleReconnectIfNeeded(String reason) {
        if (!autoReconnectEnabled
                || manualDisconnectRequested
                || lastDeviceAddress == null
                || lastDeviceAddress.trim().isEmpty()) {
            return;
        }

        if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) {
            updateState(ConnectionState.ERROR, "Reconnect failed");
            return;
        }

        reconnectAttempts++;

        long delay = RECONNECT_BASE_DELAY_MS * reconnectAttempts;

        updateState(
                ConnectionState.RECONNECTING,
                "Reconnecting... (" + reconnectAttempts
                        + "/" + MAX_RECONNECT_ATTEMPTS + ")"
        );

        cancelReconnect();
        mainHandler.postDelayed(reconnectRunnable, delay);

        Log.d(
                TAG,
                "Reconnect scheduled: " + reason + " delay=" + delay
        );
    }

    private void updateState(ConnectionState state, String message) {
        lastSnapshot = new StatusSnapshot(state, message);

        if (currentCallback != null) {
            currentCallback.onStateChanged(lastSnapshot);
        }
    }

    private void emitTransientMessage(String message) {
        if (currentCallback != null) {
            currentCallback.onStateChanged(
                    new StatusSnapshot(lastSnapshot.state, message)
            );
        }
    }

    private synchronized void clearOperationState() {
        operationQueue.clear();
        pendingOperation = null;
        cancelWriteTimeout();
    }

    private void closeCurrentGatt() {
        if (bluetoothGatt != null) {
            try {
                bluetoothGatt.close();
            } catch (Exception ignored) {
            }

            bluetoothGatt = null;
        }
    }

    private void forceCloseGatt(ConnectionState state, String message) {
        closeCurrentGatt();
        clearOperationState();

        notificationsReady = false;
        isDisconnecting = false;
        negotiatedMtu = 23;

        updateState(state, message);
    }

    private enum OperationType {
        DESCRIPTOR_WRITE,
        CHARACTERISTIC_WRITE
    }

    private static class BleOperation {
        final OperationType type;
        final BluetoothGattCharacteristic characteristic;
        final BluetoothGattDescriptor descriptor;
        final byte[] value;
        final int writeType;

        int retryCount = 0;

        private BleOperation(OperationType type,
                             BluetoothGattCharacteristic characteristic,
                             BluetoothGattDescriptor descriptor,
                             byte[] value,
                             int writeType) {
            this.type = type;
            this.characteristic = characteristic;
            this.descriptor = descriptor;
            this.value = value;
            this.writeType = writeType;
        }

        static BleOperation forCharacteristicWrite(
                BluetoothGattCharacteristic characteristic,
                byte[] value,
                int writeType
        ) {
            return new BleOperation(
                    OperationType.CHARACTERISTIC_WRITE,
                    characteristic,
                    null,
                    value,
                    writeType
            );
        }

        static BleOperation forDescriptorWrite(
                BluetoothGattDescriptor descriptor,
                byte[] value
        ) {
            return new BleOperation(
                    OperationType.DESCRIPTOR_WRITE,
                    null,
                    descriptor,
                    value,
                    0
            );
        }
    }
}