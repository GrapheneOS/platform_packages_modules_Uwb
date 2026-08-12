/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.ranging.rangingtestapp;

import android.ranging.oob.TransportHandle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

public class OobWifiMdnsServer implements TransportHandle {
    private static final String TAG = "OobWifiMdnsServer";
    private final LoggingListener mLoggingListener;
    private final int mPort;
    private final OobWifiMdnsServerThread mServerThread;
    private final CountDownLatch mSocketCountDownLatch = new CountDownLatch(1);
    private Socket mSocket;
    private ServerSocket mServerSocket;
    private OutputStream mOutputStream;
    private InputStream mInputStream;
    private volatile ReceiveCallback mReceiveCallback;
    private volatile Executor mReceiveExecutor;
    @Nullable private final ConnectionListener mListener;
    @NonNull private Sleeper mSleeper = Sleeper.DEFAULT;

    public interface ConnectionListener {
        void onConnected(String peerAddress);

        default void onClosed() {}
    }

    public OobWifiMdnsServer(
            int port, LoggingListener loggingListener,
            @Nullable ConnectionListener listener) {
        mLoggingListener = loggingListener;
        mPort = port;
        mListener = listener;
        mServerThread = new OobWifiMdnsServerThread();
        mServerThread.start();
    }

    public OobWifiMdnsServer(int port, LoggingListener loggingListener) {
        this(port, loggingListener, null);
    }

    public void setSleeper(@NonNull Sleeper sleeper) {
        mSleeper = sleeper;
    }

    @Override
    public void sendData(byte[] data) {
        try {
            if (mOutputStream != null) {
                mOutputStream.write(data);
                mOutputStream.flush();
            }
        } catch (IOException e) {
            printLog("Failed to send data " + e);
            if (mReceiveExecutor != null && mReceiveCallback != null) {
                mReceiveExecutor.execute(() -> {
                    if (mReceiveCallback != null) mReceiveCallback.onSendFailed();
                });
            }
        }
    }

    @Override
    public void registerReceiveCallback(Executor executor, ReceiveCallback callback) {
        mReceiveExecutor = executor;
        mReceiveCallback = callback;
    }

    public boolean waitForSocketCreation() {
        boolean success = false;
        try {
            success = mSocketCountDownLatch.await(1, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
            printLog("Failed to wait for socket " + e);
        }
        if (!success) printLog("Timed out waiting for socket creation");
        return success && mSocket != null && mSocket.isConnected();
    }

    public class OobWifiMdnsServerThread extends Thread {
        private OobWifiMdnsServerConnectionThread mConnectionThread;

        @Override
        public void run() {
            try {
                mServerSocket = new ServerSocket(mPort);
                printLog("Listening on Wi-Fi MDNS ServerSocket on port: " + mPort);
                Socket socket = mServerSocket.accept();
                final String peerAddr = socket.getInetAddress().getHostAddress();
                printLog("Accepted Wi-Fi MDNS connection from: " + peerAddr);
                mConnectionThread = new OobWifiMdnsServerConnectionThread(socket);
                mConnectionThread.start();
                if (mListener != null) {
                    mListener.onConnected(peerAddr);
                }
            } catch (IOException e) {
                printLog("Failed to setup ServerSocket or accept connection: " + e);
                return;
            } finally {
                mSocketCountDownLatch.countDown();
            }
            while (!isInterrupted()) {
                try {
                    // Just keep server thread running while connection thread handles data
                    mSleeper.sleep(1000);
                } catch (InterruptedException e) {
                    break;
                }
            }
            printLog("Server thread interrupted");
            if (mConnectionThread != null) mConnectionThread.interrupt();
            try {
                if (mServerSocket != null) mServerSocket.close();
            } catch (IOException e) {
                printLog("Failed to close ServerSocket " + e);
            }
        }
    }

    public class OobWifiMdnsServerConnectionThread extends Thread {
        private static final int MAX_DATA_SIZE = 1024;

        public OobWifiMdnsServerConnectionThread(Socket socket) {
            OobWifiMdnsServer.this.mSocket = socket;
            try {
                OobWifiMdnsServer.this.mOutputStream = socket.getOutputStream();
                OobWifiMdnsServer.this.mInputStream = socket.getInputStream();
            } catch (IOException e) {
                printLog("Failed to get socket streams: " + e);
            }
        }

        @Override
        public void run() {
            while (!isInterrupted()) {
                try {
                    if (mInputStream == null) break;
                    byte[] data = new byte[MAX_DATA_SIZE];
                    int dataSize = mInputStream.read(data);
                    printLog("Received data size: " + dataSize);
                    if (dataSize > 0) {
                        // Check if it's our custom STOP signal
                        String receivedStr = new String(data, 0, dataSize);
                        if ("STOP_RANGING".equals(receivedStr)) {
                            printLog("Received STOP_RANGING signal from peer");
                            ReceiveCallback cb = mReceiveCallback;
                            mReceiveCallback = null;
                            if (mReceiveExecutor != null && cb != null) {
                                mReceiveExecutor.execute(() -> cb.onClose());
                            }
                            continue;
                        }

                        int waits = 0;
                        while ((mReceiveCallback == null || mReceiveExecutor == null)
                                && waits < 50) {
                            try {
                                mSleeper.sleep(100);
                            } catch (InterruptedException e) {
                                break;
                            }
                            waits++;
                        }
                        if (mReceiveExecutor != null && mReceiveCallback != null) {
                            final byte[] dataCopy = Arrays.copyOf(data, dataSize);
                            mReceiveExecutor.execute(() -> {
                                if (mReceiveCallback != null) {
                                    mReceiveCallback.onReceiveData(dataCopy);
                                }
                            });
                        } else {
                            printLog("Dropped received packet because "
                                    + "ReceiveCallback is not registered");
                        }
                    } else if (dataSize == -1) {
                        printLog("Stream closed by peer");
                        break;
                    }
                } catch (IOException e) {
                    printLog("Failed to read data " + e);
                    break;
                }
            }
            printLog("Server connection thread interrupted/closed");
            try {
                if (mSocket != null) mSocket.close();
            } catch (IOException e) {
                printLog("Failed to close socket " + e);
            }
            if (mReceiveExecutor != null && mReceiveCallback != null) {
                mReceiveExecutor.execute(() -> {
                    if (mReceiveCallback != null) mReceiveCallback.onClose();
                });
            }
            if (mListener != null) {
                mListener.onClosed();
            }
        }
    }

    @Override
    public void close() {
        ReceiveCallback cb = mReceiveCallback;
        mReceiveCallback = null;

        if (cb != null) {
            // Send a custom STOP signal to the peer over the persistent socket
            sendData("STOP_RANGING".getBytes());

            // Notify the local framework that the transport is "closed" for this session
            // This fixes the bug where the UI gets stuck at "stopping..."
            if (mReceiveExecutor != null) {
                mReceiveExecutor.execute(() -> cb.onClose());
            }
        }
    }

    public void shutdown() {
        mServerThread.interrupt();
        try {
            if (mServerSocket != null) mServerSocket.close();
            if (mSocket != null) mSocket.close();
        } catch (IOException e) {
            printLog("Failed to close ServerSocket on exit " + e);
        }
    }

    private void printLog(String log) {
        if (mLoggingListener != null) {
            mLoggingListener.log(log);
        }
    }
}
