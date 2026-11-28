/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.extension;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;

import org.eclipse.core.runtime.IAdapterFactory;
import org.eclipse.core.runtime.IConfigurationElement;
import org.junit.Test;

public class DecompilerAdapterTest {

    @Test
    public void configurationRetainsAdapterMetadata() {
        DecompilerAdapter adapter = new DecompilerAdapter();
        assertEquals(2, adapter.getPriority());
        assertFalse(adapter.isSingleton());
        assertFalse(adapter.isIncludeWorkbenchContribute());

        adapter.setId("adapter");
        adapter.setPriority(5);
        adapter.setOverwrite(new String[] { "previous" });
        adapter.setAdaptableType(Integer.class);
        adapter.setAdapterType(String.class);
        adapter.setSingleton(true);
        adapter.setIncludeWorkbenchContribute(true);

        assertEquals("adapter", adapter.getId());
        assertEquals("adapter", adapter.toString());
        assertEquals(5, adapter.getPriority());
        assertArrayEquals(new String[] { "previous" }, adapter.getOverwrite());
        assertSame(Integer.class, adapter.getAdaptableType());
        assertSame(String.class, adapter.getAdapterType());
        assertTrue(adapter.isSingleton());
        assertTrue(adapter.isIncludeWorkbenchContribute());
    }

    @Test
    public void adaptersWithSameIdentifierHaveEqualIdentity() {
        DecompilerAdapter first = new DecompilerAdapter();
        first.setId("shared");
        DecompilerAdapter second = new DecompilerAdapter();
        second.setId("shared");
        second.setPriority(10);
        DecompilerAdapter different = new DecompilerAdapter();
        different.setId("different");

        assertEquals(first, first);
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, different);
        assertNotEquals(first, null);
        assertNotEquals(first, "shared");
    }

    @Test
    public void configuredInstanceTakesPrecedenceOverFactory() {
        DecompilerAdapter adapter = new DecompilerAdapter();
        CountingFactory factory = new CountingFactory();
        adapter.setFactory(factory);
        adapter.setAdapterType(String.class);
        adapter.setAdapterInstance("configured");

        assertSame(factory, adapter.getFactory());
        assertEquals("configured", adapter.getAdapterInstance());
        assertEquals("configured", adapter.getAdater(1));
        assertEquals(0, factory.calls);
    }

    @Test
    public void nonSingletonInstanceIsRecreatedFromConfiguration() {
        DecompilerAdapter adapter = new DecompilerAdapter();
        Object configured = new Object();
        Object recreated = new Object();
        adapter.setAdapterInstance(configured);
        IConfigurationElement configuration = IConfigurationElement.class.cast(Proxy.newProxyInstance(
                IConfigurationElement.class.getClassLoader(), new Class<?>[] { IConfigurationElement.class },
                (proxy, method, arguments) -> {
                    if ("createExecutableExtension".equals(method.getName())) {
                        assertEquals("class", arguments[0]);
                        return recreated;
                    }
                    throw new UnsupportedOperationException(method.getName());
                }));
        adapter.setAdapterConfig(configuration);

        assertSame(recreated, adapter.getAdater("input"));
        adapter.setSingleton(true);
        assertSame(configured, adapter.getAdater("input"));
    }

    @Test
    public void singletonFactoryCachesFirstSuccessfulResult() {
        CountingFactory factory = new CountingFactory();
        DecompilerAdapter adapter = factoryAdapter(factory);
        adapter.setSingleton(true);

        assertEquals("1", adapter.getAdater(1));
        assertEquals("1", adapter.getAdater(2));
        assertEquals(1, factory.calls);
    }

    @Test
    public void singletonFactoryRetriesAfterMissingAdapter() {
        CountingFactory factory = new CountingFactory();
        DecompilerAdapter adapter = factoryAdapter(factory);
        adapter.setSingleton(true);

        assertNull(adapter.getAdater(null));
        assertEquals("1", adapter.getAdater(1));
        assertEquals("1", adapter.getAdater(2));
        assertEquals(2, factory.calls);
    }

    @Test
    public void nonSingletonFactoryAdaptsEachObjectSeparately() {
        CountingFactory factory = new CountingFactory();
        DecompilerAdapter adapter = factoryAdapter(factory);

        assertEquals("1", adapter.getAdater(1));
        assertEquals("2", adapter.getAdater(2));
        assertEquals(2, factory.calls);
    }

    @Test
    public void unconfiguredAdapterReturnsNull() {
        assertNull(new DecompilerAdapter().getAdater("input"));
    }

    private static DecompilerAdapter factoryAdapter(CountingFactory factory) {
        DecompilerAdapter adapter = new DecompilerAdapter();
        adapter.setFactory(factory);
        adapter.setAdapterType(String.class);
        return adapter;
    }

    private static final class CountingFactory implements IAdapterFactory {

        private int calls;

        @Override
        public <T> T getAdapter(Object adaptableObject, Class<T> adapterType) {
            calls++;
            if (adaptableObject == null) {
                return null;
            }
            return adapterType.cast(adaptableObject.toString());
        }

        @Override
        public Class<?>[] getAdapterList() {
            return new Class<?>[] { String.class };
        }
    }
}
