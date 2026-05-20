/*
 * Copyright 2025 The Android Open Source Project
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

package com.android.server.ranging.heuristic;

import static java.util.concurrent.TimeUnit.MILLISECONDS;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.AlarmManager;
import android.app.AlarmManager.OnAlarmListener;
import android.os.Handler;
import android.ranging.RangingData;
import android.ranging.RangingManager;

import androidx.annotation.NonNull;
import androidx.test.filters.SmallTest;

import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.session.ConfigurationManager.TechnologyConfig;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

@RunWith(JUnit4.class)
@SmallTest
public class StreakCounterTest {

    private static class TestHeuristic extends RangeHeuristic {
        TestHeuristic(Executor executor) {
            super(executor);
        }

        @Override
        public void onData(@NonNull RangingData data) {
            onHeuristicUpdated(0);
        }
    }

    @Rule public final MockitoRule mMockito = MockitoJUnit.rule();

    private @Mock RangingData mMockRangingData;
    private @Mock AlarmManager mMockAlarmManager;
    private @Mock(answer = Answers.RETURNS_DEEP_STUBS) RangingInjector mMockInjector;

    private final Executor mExecutor = Executors.newFixedThreadPool(10);
    private final RangeHeuristic mInnerHeuristic = new TestHeuristic(mExecutor);
    private StreakCounter mStreakCounter;
    private StreakCounter.Streak mStreak;

    @Before
    public void setup() {
        when(mMockInjector.getContext().getSystemService(eq(AlarmManager.class)))
                .thenReturn(mMockAlarmManager);

        @RangingManager.RangingTechnology int technology = RangingManager.UWB;
        TechnologyConfig mockConfig = mock(TechnologyConfig.class, Answers.RETURNS_DEEP_STUBS);

        when(mockConfig.getTechnology().getValue()).thenReturn(technology);
        when(mockConfig.getRangingInterval()).thenReturn(Duration.ofSeconds(1));
        when(mMockRangingData.getRangingTechnology()).thenReturn(technology);

        mStreakCounter = new StreakCounter(mockConfig, mExecutor, mMockInjector);
        mStreak = mStreakCounter.count(mInnerHeuristic);
    }

    public CountDownLatch expectStreak(int streak) {
        CountDownLatch latch = new CountDownLatch(1);
        mStreak.registerListener(
                value -> {
                    if ((int) value == streak) latch.countDown();
                });
        return latch;
    }

    public OnAlarmListener verifyIntervalListenerStarted() {
        ArgumentCaptor<OnAlarmListener> captor = ArgumentCaptor.forClass(OnAlarmListener.class);
        verify(mMockAlarmManager, atLeastOnce())
                .setExact(
                        anyInt(),
                        anyLong(),
                        nullable(String.class),
                        captor.capture(),
                        any(Handler.class));
        return captor.getValue();
    }

    private long captureScheduledAlarmTime() {
        ArgumentCaptor<Long> timeCaptor = ArgumentCaptor.forClass(Long.class);
        verify(mMockAlarmManager, atLeastOnce())
                .setExact(
                        anyInt(),
                        timeCaptor.capture(),
                        nullable(String.class),
                        any(),
                        any(Handler.class));
        return timeCaptor.getValue();
    }

    @Test
    public void onData_startsIntervalListenerWithBuffer() {
        // Explicitly configure the ranging interval to avoid relying on setup method defaults
        TechnologyConfig mockConfig = mock(TechnologyConfig.class, Answers.RETURNS_DEEP_STUBS);
        when(mockConfig.getTechnology().getValue()).thenReturn(RangingManager.UWB);
        when(mockConfig.getRangingInterval()).thenReturn(Duration.ofMillis(1000));
        StreakCounter streakCounter = new StreakCounter(mockConfig, mExecutor, mMockInjector);

        long startTime = android.os.SystemClock.elapsedRealtime();
        streakCounter.onData(mMockRangingData);

        long capturedTime = captureScheduledAlarmTime();
        long expectedDelayMillis = 1050; // 1000ms + 5% buffer
        long diff = capturedTime - startTime;

        Assert.assertTrue("Alarm time should include 5% buffer. Diff: " + diff,
                diff >= expectedDelayMillis && diff <= expectedDelayMillis + 1000);
    }

    @Test
    public void onData_setsSuccessStreakTo1() throws InterruptedException {
        CountDownLatch expectedStreak = expectStreak(1);
        mStreakCounter.onData(mMockRangingData);
        Assert.assertTrue(expectedStreak.await(500, MILLISECONDS));
    }

    @Test
    public void intervalTimeout_setsFailureStreakTo1() throws InterruptedException {
        CountDownLatch expectedStreak = expectStreak(-1);
        mStreakCounter.onData(mMockRangingData);
        OnAlarmListener listener = verifyIntervalListenerStarted();
        listener.onAlarm();
        Assert.assertTrue(expectedStreak.await(500, MILLISECONDS));
    }

    @Test
    public void onData_100Times_setsSuccessStreakTo100() throws InterruptedException {
        CountDownLatch expectedStreak = expectStreak(100);
        IntStream.range(0, 100).forEach(unused -> mStreakCounter.onData(mMockRangingData));
        Assert.assertTrue(expectedStreak.await(500, MILLISECONDS));
    }

    @Test
    public void intervalTimeout_100Times_setsFailureStreakTo100() throws InterruptedException {
        CountDownLatch expectedStreak = expectStreak(-100);
        mStreakCounter.onData(mMockRangingData);
        OnAlarmListener listener = verifyIntervalListenerStarted();
        IntStream.range(0, 100).forEach(unused -> listener.onAlarm());
        Assert.assertTrue(expectedStreak.await(500, MILLISECONDS));
    }

    @Test
    public void intervalTimeout_startsFailureStreak_whenSuccessStreakPreExisting()
            throws InterruptedException {
        CountDownLatch expectedStreak = expectStreak(3);
        IntStream.range(0, 3).forEach(unused -> mStreakCounter.onData(mMockRangingData));
        OnAlarmListener listener = verifyIntervalListenerStarted();
        Assert.assertTrue(expectedStreak.await(500, MILLISECONDS));

        expectedStreak = expectStreak(-1);
        listener.onAlarm();
        Assert.assertTrue(expectedStreak.await(500, MILLISECONDS));
    }

    @Test
    public void onData_startsSuccessStreak_whenFailureStreakPreExisting()
            throws InterruptedException {
        CountDownLatch expectedStreak = expectStreak(-3);
        mStreakCounter.onData(mMockRangingData);
        OnAlarmListener listener = verifyIntervalListenerStarted();
        IntStream.range(0, 3).forEach(unused -> listener.onAlarm());
        Assert.assertTrue(expectedStreak.await(500, MILLISECONDS));

        expectedStreak = expectStreak(1);
        mStreakCounter.onData(mMockRangingData);
        Assert.assertTrue(expectedStreak.await(500, MILLISECONDS));
    }

    @Test
    public void onData_forDifferentTechnology_doesNotAffectStreak() throws InterruptedException {
        CountDownLatch expectedStreak = expectStreak(1);
        mStreakCounter.onData(mMockRangingData);

        RangingData mockRangingData = mock(RangingData.class);
        when(mockRangingData.getRangingTechnology()).thenReturn(RangingManager.BLE_CS);
        mStreakCounter.onData(mockRangingData);

        Assert.assertTrue(expectedStreak.await(500, MILLISECONDS));
    }
}
