/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.uitests;


import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.jobs.ProgressProvider;
import org.eclipse.swtbot.eclipse.finder.SWTWorkbenchBot;
import org.eclipse.swtbot.swt.finder.junit.SWTBotJunit4ClassRunner;
import org.eclipse.swtbot.swt.finder.waits.DefaultCondition;
import org.eclipse.ui.internal.progress.ProgressManager;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import io.github.nbauma109.decompiler.search.BytecodeSearchIndex;

/** The progress the workbench is told about while the bytecode index is built, reloaded and pruned. */
@SuppressWarnings("restriction")
@RunWith(SWTBotJunit4ClassRunner.class)
public class IndexProgressGuiTest {

    private static final String CHECKING = "Checking application library bytecode index";
    private static final String READING = "Reading workspace classpaths for bytecode search";
    private static final String LOADING = "Loading existing bytecode index";
    private static final String INDEXING = "Indexing application library bytecode";
    private static final String PRUNING = "Removing obsolete bytecode index data";

    private final List<String> reports = new CopyOnWriteArrayList<>();
    private final SWTWorkbenchBot bot = new SWTWorkbenchBot();

    @After
    public void restoreProgressReporting() {
        Job.getJobManager().setProgressProvider(ProgressManager.getInstance());
    }

    @Test
    public void progressNamesBuildingReloadingAndPruning() throws Exception {
        BytecodeSearchIndex index = BytecodeSearchIndex.getDefault();
        index.stop();
        record();
        try (FixtureProject fixture = FixtureProject.create("index-progress-gui")) {
            index.start();
            waitFor(PRUNING);
            expect(READING, CHECKING, INDEXING, "Checking " + fixture.jarName(),
                    "Reading class list of " + fixture.jarName(), "Computing checksum of " + fixture.jarName());

            index.stop();
            reports.clear();
            index.start();
            waitFor(PRUNING);
            expect(LOADING, "Loading index of " + fixture.jarName());
            reject(INDEXING);

            reports.clear();
            index.scheduleRefresh();
            waitFor(PRUNING);
            expect("Already loaded: " + fixture.jarName());
            reject(INDEXING);
            reject(LOADING);

            reports.clear();
        }
        waitFor(PRUNING);
        reject(INDEXING);
    }

    private void record() {
        Job.getJobManager().setProgressProvider(new ProgressProvider() {
            @Override
            public IProgressMonitor createMonitor(Job job) {
                if (!CHECKING.equals(job.getName())) {
                    return new NullProgressMonitor();
                }
                return new NullProgressMonitor() {
                    @Override
                    public void setTaskName(String name) {
                        reports.add(name);
                    }

                    @Override
                    public void subTask(String name) {
                        reports.add(name);
                    }
                };
            }
        });
    }

    private void waitFor(String report) {
        bot.waitUntil(new DefaultCondition() {
            @Override
            public boolean test() {
                return reports.contains(report);
            }

            @Override
            public String getFailureMessage() {
                return "Never reported " + report + ": " + reports;
            }
        }, 60_000L);
    }

    private void expect(String... expected) {
        for (String report : expected) {
            if (!reports.contains(report)) {
                throw new AssertionError("Missing " + report + " in " + reports);
            }
        }
    }

    private void reject(String report) {
        if (reports.contains(report)) {
            throw new AssertionError("Unexpected " + report + " in " + reports);
        }
    }
}
