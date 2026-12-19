package org.checkerframework.afu.scenelib.util.coll;

import java.util.Iterator;
import java.util.Map;
import org.checkerframework.checker.modifiability.qual.Growable;
import org.checkerframework.checker.modifiability.qual.Modifiable;
import org.checkerframework.checker.modifiability.qual.Replaceable;
import org.checkerframework.checker.modifiability.qual.Shrinkable;

/**
 * A {@link VivifyingMap} is a map with two additional methods:
 *
 * <ul>
 *   <li>{@link #getVivify} is like {@code get}, but it never returns null; instead, it stores an
 *       empty value and returns that.
 *   <li>{@link #prune} removes empty values.
 * </ul>
 *
 * @param <K> the type of the map keys
 * @param <V> the type of the map values
 */
public abstract class VivifyingMap<K, V> extends WrapperMap<K, V> {
  /**
   * Constructs a new {@link VivifyingMap} backed by the given map. All reads and writes to this
   * {@link VivifyingMap} go through to the backing map. However, since the {@link VivifyingMap}
   * generally provides a superset of the functionality of the backing map, it is rarely useful to
   * access the backing map directly; the parameter is given mainly so you can provide a new map of
   * your favorite class ({@link java.util.HashMap}, {@link java.util.LinkedHashMap}, etc.).
   *
   * @param back the backing map
   */
  public @Modifiable VivifyingMap(@Modifiable Map<K, V> back) {
    super(back);
  }

  /**
   * Like {@code get()}, this returns the value to which the specified key is mapped. However, this
   * never returns null. If the key is not currently mapped to a value, this method stores a new
   * empty value, then returns that.
   *
   * @param k a key
   * @return the value to which {@code k} is mapped, which this method creates if necessary
   */
  @SuppressWarnings("nullness:argument") // a null key is permitted if the backing map permits it
  public V getVivify(@Growable @Replaceable VivifyingMap<K, V> this, K k) {
    if (containsKey(k)) {
      return get(k);
    } else {
      V v = createValueFor(k);
      put(k, v);
      return v;
    }
  }

  /**
   * Returns a new, "empty" value to which the key {@code k} can be mapped; subclasses must
   * implement.
   *
   * @param k the key to create a value for
   * @return a new, "empty" value to which the key {@code k} can be mapped
   */
  protected abstract V createValueFor(K k);

  /**
   * Prunes this map by deleting entries with empty values.
   *
   * <p>The receiver must be {@code @Shrinkable}, because pruning removes entries from the map.
   */
  @SuppressWarnings("modifiability:method.invocation") // nested VivifyingMaps are @Modifiable
  public void prune(@Shrinkable VivifyingMap<K, V> this) {
    // It would be cleaner to write
    //   for (Map.Entry<K, V> entry : entrySet()) {
    // but using an iterator affords efficient deletion.
    for (@Shrinkable Iterator<Map.Entry<K, V>> ei = entrySet().iterator(); ei.hasNext(); ) {
      V value = ei.next().getValue();
      if (value instanceof VivifyingMap<?, ?> vm) {
        vm.prune();
      }
      if (isEmptyValue(value)) {
        ei.remove();
      }
    }
  }

  /**
   * Returns true if the given value is "empty" -- that is, it is the same as what {@link
   * #getVivify} would create.
   *
   * <p>This method does not recursively prune its argument, and it does not need to.
   */
  protected abstract boolean isEmptyValue(V v);
}
