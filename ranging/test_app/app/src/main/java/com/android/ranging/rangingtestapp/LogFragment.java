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

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;

public class LogFragment extends Fragment {

    private TextView mLogText;
    private NestedScrollView mScrollView;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_log, container, false);
        mLogText = root.findViewById(R.id.text_log);
        mScrollView = (NestedScrollView) root;
        return root;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // We might need a more robust way to get the current LoggingListener
        // but for now, we'll try to get it from the singleton.
        LoggingListener loggingListener = LoggingListener.getInstance();
        if (loggingListener != null) {
            String fullLog = loggingListener.getFullLog();
            if (mLogText != null && fullLog != null) {
                mLogText.setText(fullLog);
            }
            // Clear any pending logs before we start observing so we don't duplicate
            loggingListener.getNewLogs();
        }
        observeLogs();
    }

    private void observeLogs() {
        LoggingListener loggingListener = LoggingListener.getInstance();
        if (loggingListener != null) {
            loggingListener
                    .getLogUpdateTrigger()
                    .observe(
                            getViewLifecycleOwner(),
                            trigger -> {
                                if (mLogText != null) {
                                    String newLogs = loggingListener.getNewLogs();
                                    if (!newLogs.isEmpty()) {
                                        mLogText.append(newLogs);
                                        if (mScrollView != null) {
                                            mScrollView.post(
                                                    () -> mScrollView.fullScroll(View.FOCUS_DOWN));
                                        }
                                    }
                                }
                            });
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        // Re-check in case instance changed while we were paused
        observeLogs();
    }
}
