/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.core.runtime.CoreException;
import org.junit.Test;

import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.Kind;

@SuppressWarnings("restriction")
public class SqliteEntryStoreTest {

    @Test
    public void qualifiedNameIndexOnlyStoresDistinctQualifiedNames() throws Exception {
        try (Connection conn = databaseWithEntries();
                Statement stmt = conn.createStatement()) {
            String indexSql = null;
            try (ResultSet rs = stmt.executeQuery(
                    "SELECT sql FROM sqlite_master WHERE type = 'index' AND name = 'idx_entries_distinct_qname'")) { //$NON-NLS-1$
                if (rs.next()) {
                    indexSql = rs.getString(1);
                }
            }
            assertNotNull(indexSql);
            assertTrue(indexSql.contains("WHERE qualified_name_id != name_id")); //$NON-NLS-1$

            try (ResultSet rs = stmt.executeQuery(
                    "SELECT COUNT(*) FROM entries INDEXED BY idx_entries_distinct_qname " + //$NON-NLS-1$
                            "WHERE qualified_name_id != name_id")) { //$NON-NLS-1$
                assertTrue(rs.next());
                assertEquals(2, rs.getInt(1));
            }
            try (ResultSet rs = stmt.executeQuery(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND name = 'idx_entries_qname'")) { //$NON-NLS-1$
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1));
            }
        }
    }

    @Test
    public void qualifiedNameQueriesStillReturnEqualAndDistinctNamesOnce() throws Exception {
        try (Connection conn = databaseWithEntries(); SqliteEntryStore store = new SqliteEntryStore(conn, new Object(), 1)) {

            List<BytecodeSearchEntry> matches = new ArrayList<>();
            store.collect(Kind.METHOD, "alpha", "pkg.beta", false, matches::add); //$NON-NLS-1$ //$NON-NLS-2$
            assertEquals(3, matches.size());
            assertEquals(1, matches.stream().filter(entry -> "alpha".equals(entry.getName()) //$NON-NLS-1$
                    && "pkg.beta".equals(entry.getQualifiedName())).count()); //$NON-NLS-1$

            matches.clear();
            store.collect(Kind.METHOD, "", "pkg.beta", false, matches::add); //$NON-NLS-1$ //$NON-NLS-2$
            assertEquals(2, matches.size());
            assertTrue(matches.stream().allMatch(entry -> "pkg.beta".equals(entry.getQualifiedName()))); //$NON-NLS-1$

            matches.clear();
            store.collect(Kind.METHOD, "ignored", "pkg.Gamma", false, matches::add); //$NON-NLS-1$ //$NON-NLS-2$
            assertEquals(1, matches.size());
            assertEquals("pkg.Gamma", matches.get(0).getName()); //$NON-NLS-1$
            assertFalse(matches.get(0).isDeclaration());
        }
    }

    @Test
    public void identicalJarLocationsShareEntriesAndTranslateElementHandles() throws Exception {
        try (Connection conn = databaseWithEntries()) {
            SqliteEntryStore.JarRegistration first = SqliteEntryStore.registerJar(conn,
                    "=first", "/tmp/first.jar", 2, 200, 21, 22, "shared-hash"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            SqliteEntryStore.JarRegistration second = SqliteEntryStore.registerJar(conn,
                    "=second", "/tmp/second.jar", 3, 200, 21, 22, "shared-hash"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

            assertTrue(first.needsIndexing());
            assertFalse(second.needsIndexing());
            assertEquals(first.jarId(), second.jarId());
            assertEquals(second.jarId(), SqliteEntryStore.findJar(conn, new Object(),
                    new SqliteEntryStore.JarKey("=second", "/tmp/second.jar", 3, 200, 21, 22, "shared-hash"))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
            try (Statement stmt = conn.createStatement();
                    ResultSet rs = stmt.executeQuery(
                            "SELECT (SELECT COUNT(*) FROM jars), (SELECT COUNT(*) FROM jar_locations)")) { //$NON-NLS-1$
                assertTrue(rs.next());
                assertEquals(2, rs.getInt(1)); // fixture content plus one shared content row
                assertEquals(3, rs.getInt(2)); // fixture location plus both aliases
            }

            SqliteEntryStore aliasStore = new SqliteEntryStore(conn, new Object(), 1, false, "=alias"); //$NON-NLS-1$
            List<BytecodeSearchEntry> matches = new ArrayList<>();
            aliasStore.collect(Kind.METHOD, "alpha", "alpha", false, matches::add); //$NON-NLS-1$ //$NON-NLS-2$
            assertEquals(2, matches.size());
            assertTrue(matches.stream().anyMatch(
                    entry -> "=alias/pkg/Type.class".equals(entry.getElementHandle()))); //$NON-NLS-1$
        }
    }

    @Test
    public void restoresStrippedHandlesForIndexedAndAliasedRoots() throws Exception {
        try (Connection conn = SqliteEntryStore.openInMemoryDatabase();
                Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    INSERT INTO jars(id, root_handle, path, last_modified, file_length, runtime_version, file_crc,
                            content_hash)
                    VALUES(1, '=canonical/lib.jar', '/tmp/lib.jar', 1, 1, 21, 1, 'stripped-hash')"""); //$NON-NLS-1$
            stmt.executeUpdate("""
                    INSERT INTO strings(id, value) VALUES
                    (1, 'run'), (2, '<pkg(Type.class[Type~run'), (3, '=other/other.jar<pkg(Other.class'),
                    (4, '=canonical/lib.jar')"""); //$NON-NLS-1$
            stmt.executeUpdate("""
                    INSERT INTO entries(jar_id, kind, declaration, access_flags, type_category,
                            element_handle_id, name_id, qualified_name_id) VALUES
                    (1, 1, 0, 0, 0, 2, 1, 1),
                    (1, 1, 0, 0, 0, 3, 1, 1),
                    (1, 1, 0, 0, 0, 4, 1, 1),
                    (1, 1, 0, 0, 0, 0, 1, 1)"""); //$NON-NLS-1$

            try (SqliteEntryStore canonicalStore = new SqliteEntryStore(conn, new Object(), 1);
                    SqliteEntryStore aliasStore = new SqliteEntryStore(conn, new Object(), 1, false, "=alias/lib.jar")) { //$NON-NLS-1$
                List<BytecodeSearchEntry> canonicalMatches = new ArrayList<>();
                canonicalStore.collect(Kind.METHOD, "run", "run", false, canonicalMatches::add); //$NON-NLS-1$ //$NON-NLS-2$
                assertEquals(4, canonicalMatches.size());
                assertTrue(canonicalMatches.stream().anyMatch(
                        entry -> "=canonical/lib.jar<pkg(Type.class[Type~run".equals(entry.getElementHandle()))); //$NON-NLS-1$
                assertTrue(canonicalMatches.stream().anyMatch(
                        entry -> "=other/other.jar<pkg(Other.class".equals(entry.getElementHandle()))); //$NON-NLS-1$
                assertTrue(canonicalMatches.stream().anyMatch(
                        entry -> "=canonical/lib.jar".equals(entry.getElementHandle()))); //$NON-NLS-1$
                assertTrue(canonicalMatches.stream().anyMatch(entry -> entry.getElementHandle() == null));

                List<BytecodeSearchEntry> aliasMatches = new ArrayList<>();
                aliasStore.collect(Kind.METHOD, "run", "run", false, aliasMatches::add); //$NON-NLS-1$ //$NON-NLS-2$
                assertEquals(4, aliasMatches.size());
                assertTrue(aliasMatches.stream().anyMatch(
                        entry -> "=alias/lib.jar<pkg(Type.class[Type~run".equals(entry.getElementHandle()))); //$NON-NLS-1$
                assertTrue(aliasMatches.stream().anyMatch(
                        entry -> "=other/other.jar<pkg(Other.class".equals(entry.getElementHandle()))); //$NON-NLS-1$
                assertTrue(aliasMatches.stream().anyMatch(
                        entry -> "=alias/lib.jar".equals(entry.getElementHandle()))); //$NON-NLS-1$
            }
        }
    }

    @Test
    public void fingerprintLookupDoesNotNeedContentHashButRejectsChangedMetadata() throws Exception {
        try (Connection conn = databaseWithEntries()) {
            Object lock = new Object();
            assertEquals(1, SqliteEntryStore.findJarByFingerprint(conn, lock,
                    new SqliteEntryStore.JarKey("=canonical", "/tmp/test.jar", 1, 1, 21, 1, null))); //$NON-NLS-1$ //$NON-NLS-2$
            // A modified jar changes its ZIP entry fingerprint even if mtime and length are kept.
            assertEquals(-1, SqliteEntryStore.findJarByFingerprint(conn, lock,
                    new SqliteEntryStore.JarKey("=canonical", "/tmp/test.jar", 1, 1, 21, 2, null))); //$NON-NLS-1$ //$NON-NLS-2$
            // Changed mtime, length and runtime version must invalidate the location cache too.
            assertEquals(-1, SqliteEntryStore.findJarByFingerprint(conn, lock,
                    new SqliteEntryStore.JarKey("=canonical", "/tmp/test.jar", 2, 1, 21, 1, null))); //$NON-NLS-1$ //$NON-NLS-2$
            assertEquals(-1, SqliteEntryStore.findJarByFingerprint(conn, lock,
                    new SqliteEntryStore.JarKey("=canonical", "/tmp/test.jar", 1, 2, 21, 1, null))); //$NON-NLS-1$ //$NON-NLS-2$
            assertEquals(-1, SqliteEntryStore.findJarByFingerprint(conn, lock,
                    new SqliteEntryStore.JarKey("=canonical", "/tmp/test.jar", 1, 1, 17, 1, null))); //$NON-NLS-1$ //$NON-NLS-2$
            assertEquals(-1, SqliteEntryStore.findJarByFingerprint(conn, lock,
                    new SqliteEntryStore.JarKey("=other", "/tmp/test.jar", 1, 1, 21, 1, null))); //$NON-NLS-1$ //$NON-NLS-2$
        }
    }

    @Test
    public void initSchemaKeepsCurrentDataAndResetsLegacySchema() throws Exception {
        try (Connection conn = SqliteEntryStore.openInMemoryDatabase();
                Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("INSERT INTO strings(value) VALUES('kept')"); //$NON-NLS-1$
            SqliteEntryStore.initSchema(conn);
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM strings WHERE value = 'kept'")) { //$NON-NLS-1$
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
        }

        try (Connection conn = SqliteEntryStore.openInMemoryDatabase();
                Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TABLE entries"); //$NON-NLS-1$
            stmt.execute("DROP TABLE jar_locations"); //$NON-NLS-1$
            stmt.execute("DROP TABLE jars"); //$NON-NLS-1$
            stmt.execute("DROP TABLE strings"); //$NON-NLS-1$
            stmt.execute("CREATE TABLE entries (id INTEGER PRIMARY KEY, normalized_name TEXT)"); //$NON-NLS-1$
            stmt.execute("CREATE TABLE jars (id INTEGER PRIMARY KEY, root_handle TEXT, path TEXT)"); //$NON-NLS-1$
            stmt.execute("INSERT INTO jars(id, root_handle, path) VALUES(1, '=old', '/tmp/old.jar')"); //$NON-NLS-1$

            SqliteEntryStore.initSchema(conn);

            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM pragma_table_info('jars') " + //$NON-NLS-1$
                    "WHERE name = 'content_hash'")) { //$NON-NLS-1$
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM sqlite_master " + //$NON-NLS-1$
                    "WHERE type = 'table' AND name = 'jar_locations'")) { //$NON-NLS-1$
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM jars")) { //$NON-NLS-1$
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1));
            }
        }
    }

    @Test
    public void pruneOrphanJarRowsReportsWhetherAnythingWasRemoved() throws Exception {
        try (Connection conn = databaseWithEntries()) {
            Map<String, Integer> liveLocations = new HashMap<>();
            assertTrue(SqliteEntryStore.pruneOrphanJarRows(conn, liveLocations));
            assertFalse(SqliteEntryStore.pruneOrphanJarRows(conn, liveLocations));
        }
    }

    @Test
    public void registrationReusesContentAndReplacesChangedLocation() throws Exception {
        try (Connection connection = SqliteEntryStore.openInMemoryDatabase()) {
            connection.setAutoCommit(false);
            SqliteEntryStore.JarRegistration first = SqliteEntryStore.registerJar(connection,
                    "=first", "/first.jar", 1, 100, 25, 42, "hash-one");
            SqliteEntryStore.JarRegistration alias = SqliteEntryStore.registerJar(connection,
                    "=alias", "/alias.jar", 2, 100, 25, 42, "hash-one");
            SqliteEntryStore.JarRegistration replacement = SqliteEntryStore.registerJar(connection,
                    "=first", "/first.jar", 3, 200, 25, 43, "hash-two");
            connection.commit();

            assertTrue(first.needsIndexing());
            assertFalse(alias.needsIndexing());
            assertTrue(replacement.needsIndexing());
            assertEquals(first.jarId(), alias.jarId());
            assertNotEquals(first.jarId(), replacement.jarId());

            Object lock = new Object();
            assertEquals(-1, SqliteEntryStore.findJar(connection, lock,
                    new SqliteEntryStore.JarKey("=first", "/first.jar", 1, 100, 25, 42, "hash-one")));
            assertEquals(replacement.jarId(), SqliteEntryStore.findJar(connection, lock,
                    new SqliteEntryStore.JarKey("=first", "/first.jar", 3, 200, 25, 43, "hash-two")));
            assertEquals(-1, SqliteEntryStore.findJar(connection, lock,
                    new SqliteEntryStore.JarKey("=first", "/first.jar", 3, 200, 25, 43, "wrong-hash")));
            assertEquals(first.jarId(), SqliteEntryStore.findJar(connection, lock,
                    new SqliteEntryStore.JarKey("=alias", "/alias.jar", 2, 100, 25, 42, "hash-one")));

            Map<String, Integer> live = Map.of("=first" + '\0' + "/first.jar", replacement.jarId());
            assertTrue(SqliteEntryStore.pruneOrphanJarRows(connection, live));
            assertFalse(SqliteEntryStore.pruneOrphanJarRows(connection, live));
            assertEquals(-1, SqliteEntryStore.findJar(connection, lock,
                    new SqliteEntryStore.JarKey("=alias", "/alias.jar", 2, 100, 25, 42, "hash-one")));
            connection.commit();
        }
    }

    @Test
    public void wildcardAndSingleNameQueriesRespectKindAndBlankInputs() throws Exception {
        try (Connection connection = databaseWithEntries();
                SqliteEntryStore store = new SqliteEntryStore(connection, new Object(), 1)) {
            assertEquals(4, store.size());
            List<BytecodeSearchEntry> matches = new ArrayList<>();
            store.collect(Kind.METHOD, null, null, true, matches::add);
            assertEquals(4, matches.size());
            matches.clear();
            store.collect(Kind.FIELD, null, null, true, matches::add);
            assertTrue(matches.isEmpty());
            store.collect(Kind.METHOD, null, null, false, matches::add);
            store.collect(Kind.METHOD, " ", "", false, matches::add);
            assertTrue(matches.isEmpty());
            store.collect(Kind.METHOD, "alpha", null, false, matches::add);
            assertEquals(2, matches.size());
            matches.clear();
            store.collect(Kind.METHOD, null, "pkg.Gamma", false, matches::add);
            assertEquals(1, matches.size());
            assertEquals("pkg.Gamma", matches.get(0).getName());
        }
    }

    @Test
    public void missingJarHasNoEntriesAndSharedConnectionRemainsOpen() throws Exception {
        try (Connection connection = databaseWithEntries()) {
            try (SqliteEntryStore store = new SqliteEntryStore(connection, new Object(), -1)) {
                assertEquals(0, store.size());
                List<BytecodeSearchEntry> matches = new ArrayList<>();
                store.collect(Kind.METHOD, null, null, true, matches::add);
                assertTrue(matches.isEmpty());
            }
            assertFalse(connection.isClosed());
        }
    }

    @Test
    public void ownedConnectionIsClosedAndQueryFailureIsReported() throws Exception {
        try (Connection connection = databaseWithEntries();
                SqliteEntryStore store = new SqliteEntryStore(connection, new Object(), 1, true)) {
            store.close();
            assertTrue(connection.isClosed());
            CoreException failure = assertThrows(CoreException.class,
                    () -> store.collect(Kind.METHOD, null, null, true, entry -> { }));
            assertEquals("io.github.nbauma109.decompiler", failure.getStatus().getPlugin());
            assertNotNull(failure.getCause());
        }
    }

    @Test
    public void removesOnlyStringsThatAreNotReferencedByAnyEntry() throws Exception {
        try (Connection connection = databaseWithEntries(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO strings(id, value) VALUES(99, 'unused')");
            SqliteEntryStore.pruneOrphanStrings(connection);
            try (ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM strings")) {
                assertTrue(rows.next());
                assertEquals(5, rows.getInt(1));
            }
        }
    }

    private static Connection databaseWithEntries() throws Exception {
        Connection conn = SqliteEntryStore.openInMemoryDatabase();
        try (Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    INSERT INTO jars(id, root_handle, path, last_modified, file_length, runtime_version, file_crc,
                            content_hash)
                    VALUES(1, '=canonical', '/tmp/test.jar', 1, 1, 21, 1, 'fixture-hash')"""); //$NON-NLS-1$
            stmt.executeUpdate("""
                    INSERT INTO jar_locations(root_handle, path, last_modified, file_length, jar_id)
                    VALUES('=canonical', '/tmp/test.jar', 1, 1, 1)"""); //$NON-NLS-1$
            stmt.executeUpdate("""
                    INSERT INTO strings(id, value) VALUES
                    (1, 'alpha'), (2, 'beta'), (3, 'pkg.beta'), (4, 'pkg.Gamma'),
                    (5, '=canonical/pkg/Type.class')"""); //$NON-NLS-1$
            stmt.executeUpdate("""
                    INSERT INTO entries(jar_id, kind, declaration, access_flags, type_category,
                            element_handle_id, name_id, qualified_name_id) VALUES
                    (1, 1, 0, 0, 0, 5, 1, 1),
                    (1, 1, 0, 0, 0, 0, 2, 3),
                    (1, 1, 0, 0, 0, 0, 1, 3),
                    (1, 1, 0, 0, 0, 0, 4, 4)"""); //$NON-NLS-1$
        }
        return conn;
    }
}
