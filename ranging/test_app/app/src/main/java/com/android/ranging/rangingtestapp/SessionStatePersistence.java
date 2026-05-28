/*
 * Copyright (C) 2026 The Android Open Source Project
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

import android.content.Context;
import android.content.SharedPreferences;

public final class SessionStatePersistence {
    private static final String PREF_NAME = "RangingSessionStatePref";
    private static final String KEY_NAV_DESTINATION = "nav_destination";

    private static final String KEY_INIT_TECH = "init_tech";
    private static final String KEY_INIT_FREQ = "init_freq";
    private static final String KEY_INIT_DURATION = "init_duration";
    private static final String KEY_INIT_TRANSPORT = "init_transport";

    private static final String KEY_RESP_TECH = "resp_tech";
    private static final String KEY_RESP_FREQ = "resp_freq";
    private static final String KEY_RESP_DURATION = "resp_duration";
    private static final String KEY_RESP_TRANSPORT = "resp_transport";

    public static void saveNavDestination(Context context, int destinationId) {
        SharedPreferences.Editor editor =
                context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit();
        editor.putInt(KEY_NAV_DESTINATION, destinationId);
        editor.apply();
    }

    public static int getNavDestination(Context context) {
        SharedPreferences pref = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return pref.getInt(KEY_NAV_DESTINATION, R.id.navigation_initiator); // Default to initiator
    }

    public static void saveInitiatorState(
            Context context, String technology, String freq, int duration, int transportId) {
        SharedPreferences.Editor editor =
                context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit();
        editor.putString(KEY_INIT_TECH, technology);
        editor.putString(KEY_INIT_FREQ, freq);
        editor.putInt(KEY_INIT_DURATION, duration);
        editor.putInt(KEY_INIT_TRANSPORT, transportId);
        editor.apply();
    }

    public static String getInitiatorTech(Context context, String defaultValue) {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_INIT_TECH, defaultValue);
    }

    public static String getInitiatorFreq(Context context, String defaultValue) {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_INIT_FREQ, defaultValue);
    }

    public static int getInitiatorDuration(Context context, int defaultValue) {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_INIT_DURATION, defaultValue);
    }

    public static int getInitiatorTransport(Context context, int defaultValue) {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_INIT_TRANSPORT, defaultValue);
    }

    public static void saveResponderState(
            Context context, String technology, String freq, int duration, int transportId) {
        SharedPreferences.Editor editor =
                context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit();
        editor.putString(KEY_RESP_TECH, technology);
        editor.putString(KEY_RESP_FREQ, freq);
        editor.putInt(KEY_RESP_DURATION, duration);
        editor.putInt(KEY_RESP_TRANSPORT, transportId);
        editor.apply();
    }

    public static String getResponderTech(Context context, String defaultValue) {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_RESP_TECH, defaultValue);
    }

    public static String getResponderFreq(Context context, String defaultValue) {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_RESP_FREQ, defaultValue);
    }

    public static int getResponderDuration(Context context, int defaultValue) {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_RESP_DURATION, defaultValue);
    }

    public static int getResponderTransport(Context context, int defaultValue) {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_RESP_TRANSPORT, defaultValue);
    }
}
