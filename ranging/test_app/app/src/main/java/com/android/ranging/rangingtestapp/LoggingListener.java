/*
 * Copyright 2024 The Android Open Source Project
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

import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import android.widget.Toast;

import androidx.lifecycle.MutableLiveData;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;

public class LoggingListener {
    private static String LOG_FILE_NAME = "logs.txt";

    private final Context mContext;
    private final File mLogFile;
    private final boolean mIsResponder;
    private final boolean mIsDlTdoa;
    private final MutableLiveData<Long> mLogUpdateTrigger = new MutableLiveData<>();
    private final StringBuilder mLogHistory = new StringBuilder();
    private final StringBuilder mPendingUiLogs = new StringBuilder();
    private long mUpdateCounter = 0;

    private static LoggingListener sInstance;
    public static LoggingListener getInstance() {
        return sInstance;
    }

    public LoggingListener(Context context, boolean isResponder, boolean isDlTdoa) {
        mContext = context;
        mIsResponder = isResponder;
        mIsDlTdoa = isDlTdoa;
        mLogFile = new File(context.getFilesDir(), LOG_FILE_NAME);
        if (mLogFile.exists()) {
            mLogFile.delete(); // Clear previous session logs
        }
        sInstance = this;
    }

    public LoggingListener(Context context, boolean isResponder) {
        mContext = context;
        mIsResponder = isResponder;
        mIsDlTdoa = false;
        mLogFile = new File(context.getFilesDir(), LOG_FILE_NAME);
        if (mLogFile.exists()) {
            mLogFile.delete(); // Clear previous session logs
        }
        sInstance = this;
    }

    public void log(String log) {
        String logLine = log + "\n";
        synchronized (mLogHistory) {
            mLogHistory.append(logLine);
            if (mLogHistory.length() > 50000) {
                mLogHistory.delete(0, mLogHistory.length() - 40000);
            }
            mPendingUiLogs.append(logLine);
            if (mPendingUiLogs.length() > 50000) {
                mPendingUiLogs.delete(0, mPendingUiLogs.length() - 40000);
            }
        }
        mLogUpdateTrigger.postValue(++mUpdateCounter);
        Log.i(mIsDlTdoa ? "DL-Tdoa" : (mIsResponder ? "Responder" : "Initiator"), log);
        FileWriter fw = null;
        try {
            fw = new FileWriter(mLogFile, true);
            fw.write(logLine);
        } catch (IOException e) {
        } finally {
            try {
                if (fw != null) fw.close();
            } catch (IOException e) {}
        }
    }

    public MutableLiveData<Long> getLogUpdateTrigger() {
        return mLogUpdateTrigger;
    }

    public String getNewLogs() {
        synchronized (mLogHistory) {
            String newLogs = mPendingUiLogs.toString();
            mPendingUiLogs.setLength(0);
            return newLogs;
        }
    }

    public String getFullLog() {
        synchronized (mLogHistory) {
            return mLogHistory.toString();
        }
    }

    public void openLogFile() {
        Uri path = Uri.fromFile(mLogFile);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | FLAG_ACTIVITY_NEW_TASK);
        intent.setAction(Intent.ACTION_VIEW);
        intent.setData(path);
        intent.setType("text/plain");
        try {
            mContext.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(mContext, "No application found", Toast.LENGTH_SHORT).show();
        }
    }
}
