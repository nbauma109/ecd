/*******************************************************************************
 * © 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.source.attach.finder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedList;

import org.junit.Test;

/**
 * Drives the two ways out of a worker of {@link FinderManager} which {@link FinderManagerTest} reaches only by a
 * race, as it depends on when a worker is canceled or interrupted: the worker is run on the thread of the test, so
 * nothing is left to timing.
 */
public class FinderManagerWorkerTest {

    @Test(timeout = 30000)
    public void workerCanceledBeforeItRunsLeavesTheQueuedWorkAlone() throws ReflectiveOperationException {
        Object queue = newQueue();
        addWork(queue, "a-library-which-must-not-be-read.jar");
        Thread worker = newWorker(queue);
        Field canceled = worker.getClass().getDeclaredField("canceled");
        canceled.setAccessible(true);
        canceled.setBoolean(worker, true);

        worker.run();

        assertEquals("a canceled worker takes no more work", 1, queued(queue).size());
    }

    @Test(timeout = 30000)
    public void workerWaitingForWorkStopsWhenItIsInterrupted() throws ReflectiveOperationException {
        Object queue = newQueue();
        Thread worker = newWorker(queue);

        Thread.currentThread().interrupt();
        try {
            worker.run(); // the wait for work throws at once on an interrupted thread
        } finally {
            Thread.interrupted(); // never leave the flag set for the next test
        }

        assertFalse("nothing was taken from the queue", !queued(queue).isEmpty());
    }

    private static Object newQueue() throws ReflectiveOperationException {
        Constructor<?> constructor = Class.forName(FinderManager.class.getName() + "$WorkQueue").getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    private static void addWork(Object queue, String work) throws ReflectiveOperationException {
        Method addWork = queue.getClass().getDeclaredMethod("addWork", String.class);
        addWork.setAccessible(true);
        addWork.invoke(queue, work);
    }

    @SuppressWarnings("unchecked")
    private static LinkedList<String> queued(Object queue) throws ReflectiveOperationException {
        Field field = queue.getClass().getDeclaredField("queue");
        field.setAccessible(true);
        return (LinkedList<String>) field.get(queue);
    }

    private static Thread newWorker(Object queue) throws ReflectiveOperationException {
        Class<?> workerClass = Class.forName(FinderManager.class.getName() + "$Worker");
        Constructor<?> constructor = workerClass.getDeclaredConstructor(queue.getClass(), java.util.List.class);
        constructor.setAccessible(true);
        return (Thread) constructor.newInstance(queue, new ArrayList<SourceFileResult>());
    }
}
