/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.ILogListener;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import io.github.nbauma109.decompiler.JavaDecompilerPlugin;

/** The state of the index which does not depend on the libraries of the workspace. */
public class BytecodeSearchIndexRefreshTest {

    @Before
    public void stopIndex() {
        BytecodeSearchIndex.getDefault().stop();
    }

    @After
    public void startIndex() {
        BytecodeSearchIndex.getDefault().start();
    }

    @Test
    public void searchOfAnEmptyIndexIsEstimatedAtTheMinimum() {
        assertEquals(50, new ApplicationLibrarySearchParticipant().estimateTicks(null));
    }

    @Test
    public void failedRefreshIsLoggedAndEndsTheMonitor() throws Exception {
        AtomicBoolean done = new AtomicBoolean();
        IProgressMonitor failing = new NullProgressMonitor() {
            @Override
            public void setTaskName(String name) {
                throw new IllegalStateException("refresh failure of the test");
            }

            @Override
            public void subTask(String name) {
                throw new IllegalStateException("refresh failure of the test");
            }

            @Override
            public void done() {
                done.set(true);
            }
        };
        Method refresh = BytecodeSearchIndex.class.getDeclaredMethod("refresh", IProgressMonitor.class);
        refresh.setAccessible(true);
        List<String> logged = new CopyOnWriteArrayList<>();
        ILogListener listener = (status, plugin) -> logged.add(status.getMessage());
        ILog log = JavaDecompilerPlugin.getDefault().getLog();
        log.addLogListener(listener);
        try {
            refresh.invoke(BytecodeSearchIndex.getDefault(), failing);
        } finally {
            log.removeLogListener(listener);
        }

        assertTrue(logged.contains("Failed to index application library bytecode"));
        assertTrue(done.get());
    }
}
