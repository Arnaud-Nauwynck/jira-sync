package fr.an.projectanalysis.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Thread-safe in-memory content of one repository partition, lazily loaded from disk, together with
 * the lock guarding both this content and the partition's files (snapshot + changes log).
 * <p>
 * Writers append to the changes log and update the map as a single step under the write lock (see
 * {@link #write}), so that {@link #compact} and {@link #recompact} never drop a change. Readers only
 * get copies of the map's content, so they can iterate it without holding the lock. Records must not
 * be modified once stored: replace them instead (see {@link #replace}).
 */
public class LockedPartition<K, V> {

    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    private final Supplier<Map<K, V>> loader;

    private final Consumer<Collection<V>> snapshotWriter;

    private final Runnable changesClearer;

    /** null until loaded; guarded by {@link #lock}. */
    private Map<K, V> data;

    public LockedPartition(Supplier<Map<K, V>> loader, Consumer<Collection<V>> snapshotWriter, Runnable changesClearer) {
        this.loader = loader;
        this.snapshotWriter = snapshotWriter;
        this.changesClearer = changesClearer;
    }

    public V get(K key) {
        return read(map -> map.get(key));
    }

    public List<K> keys() {
        return read(map -> new ArrayList<>(map.keySet()));
    }

    public List<V> values() {
        return read(map -> new ArrayList<>(map.values()));
    }

    public int size() {
        return read(Map::size);
    }

    /** Runs {@code action} on the loaded map, under the write lock. */
    public <R> R write(Function<Map<K, V>, R> action) {
        lock.writeLock().lock();
        try {
            if (data == null) {
                data = loader.get();
            }
            return action.apply(data);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Replaces an existing record by a modified copy of it. {@code modifiedCopy} is called without
     * holding the lock, and is called again if the record was concurrently replaced in the meantime.
     * {@code changeAppender} persists the new record, under the write lock.
     *
     * @return the new record, or null if there is no record for this key
     */
    public V replace(K key, UnaryOperator<V> modifiedCopy, Consumer<V> changeAppender) {
        while (true) {
            V current = get(key);
            if (current == null) {
                return null;
            }
            V updated = modifiedCopy.apply(current);
            boolean replaced = write(map -> {
                if (map.get(key) != current) {
                    return false;
                }
                changeAppender.accept(updated);
                map.put(key, updated);
                return true;
            });
            if (replaced) {
                return updated;
            }
        }
    }

    /** Writes the in-memory content as the new snapshot, then clears the changes log. */
    public void compact() {
        write(map -> {
            writeSnapshotAndClearChanges(map);
            return null;
        });
    }

    /** Same as {@link #compact}, but after discarding the in-memory content and reloading it from disk. */
    public void recompact() {
        lock.writeLock().lock();
        try {
            Map<K, V> reloaded = loader.get();
            writeSnapshotAndClearChanges(reloaded);
            data = reloaded;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Writes a snapshot with the given records, and discards the in-memory content. */
    public void importSnapshot(Collection<V> records) {
        lock.writeLock().lock();
        try {
            snapshotWriter.accept(records);
            data = null;
        } finally {
            lock.writeLock().unlock();
        }
    }

    private void writeSnapshotAndClearChanges(Map<K, V> map) {
        snapshotWriter.accept(map.values());
        changesClearer.run();
    }

    private <R> R read(Function<Map<K, V>, R> query) {
        lock.readLock().lock();
        try {
            if (data != null) {
                return query.apply(data);
            }
        } finally {
            lock.readLock().unlock();
        }
        return write(query); // not loaded yet
    }

}
