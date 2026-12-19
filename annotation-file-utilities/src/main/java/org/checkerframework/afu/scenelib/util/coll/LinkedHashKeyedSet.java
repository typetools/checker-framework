package org.checkerframework.afu.scenelib.util.coll;

import java.util.AbstractSet;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import org.checkerframework.checker.modifiability.qual.Growable;
import org.checkerframework.checker.modifiability.qual.IteratorPolyMod;
import org.checkerframework.checker.modifiability.qual.Modifiable;
import org.checkerframework.checker.modifiability.qual.Shrinkable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

/**
 * A simple implementation of {@link KeyedSet} backed by an insertion-order {@link
 * java.util.LinkedHashMap} and its {@link java.util.LinkedHashMap#values() value collection}.
 *
 * @param <K> the type of keys
 * @param <V> the type of values
 */
public class LinkedHashKeyedSet<K, V> extends AbstractSet<V> implements KeyedSet<K, V> {
  /** Produces a key for a value. */
  private final Keyer<? extends K, ? super V> keyer;

  /** The map that backs this set. */
  // Not declared as Map because some implementations of Map prohibit null keys.
  private final @Modifiable LinkedHashMap<K, V> theMap = new LinkedHashMap<>();

  /** The values in the set. Implemented as a view into the map. */
  final @Shrinkable @IteratorPolyMod Collection<V> theValues = theMap.values();

  /**
   * Constructs a {@link LinkedHashKeyedSet} that uses the given {@link Keyer} to obtain keys for
   * elements.
   *
   * @param keyer the keyer that produces a key for each value
   */
  public @Modifiable LinkedHashKeyedSet(Keyer<? extends K, ? super V> keyer) {
    this.keyer = keyer;
  }

  @Override
  public int size() {
    return theValues.size();
  }

  @Override
  public boolean contains(Object o) {
    return theValues.contains(o);
  }

  /** An iterator over the values of this set. */
  private class KeyedSetIterator implements Iterator<V> {
    /** The iterator over the values of the backing map. */
    private final @Shrinkable Iterator<V> itr = theValues.iterator();

    @Override
    public boolean hasNext() {
      return itr.hasNext();
    }

    @Override
    @SideEffectsOnly("this")
    public V next() {
      return itr.next();
    }

    @Override
    @SideEffectsOnly("this")
    public void remove(LinkedHashKeyedSet<K, V>.@Shrinkable KeyedSetIterator this) {
      itr.remove();
    }

    /** Creates a KeyedSetIterator. */
    @Shrinkable KeyedSetIterator() {}
  }

  @Override
  public Iterator<V> iterator() {
    return new KeyedSetIterator();
  }

  @Override
  public Object[] toArray() {
    return theValues.toArray();
  }

  @Override
  public <T> T[] toArray(T[] a) {
    return theValues.toArray(a);
  }

  /**
   * Prepares for adding an element to this. Removes the given element if {@code behavior} is
   * REPLACE.
   *
   * @param behavior what action this method should take
   * @param old the element to be removed, if {@code behavior} is REPLACE
   * @return true if an element was removed
   */
  @SuppressWarnings("modifiability:method.invocation") // REPLACE removes an element, then
  // adds its replacement
  private boolean checkAdd(int behavior, V old) {
    return switch (behavior) {
      case REPLACE -> {
        remove(old);
        yield true;
      }
      case IGNORE -> false;
      case THROW_EXCEPTION -> throw new IllegalStateException();
      default -> throw new IllegalArgumentException();
    };
  }

  private static boolean eq(Object x, Object y) {
    return x == y || (x != null && x.equals(y));
  }

  @Override
  public V add(V o, int conflictBehavior, int equalBehavior) {
    K key = keyer.getKeyFor(o);
    V old = theMap.get(key);
    if (old == null
        || (eq(o, old) ? checkAdd(equalBehavior, old) : checkAdd(conflictBehavior, old))) {
      theMap.put(key, o);
    }
    return old;
  }

  @Override
  @SideEffectsOnly("this")
  public boolean add(@Growable LinkedHashKeyedSet<K, V> this, V o) {
    return add(o, THROW_EXCEPTION, IGNORE) == null;
  }

  @Override
  @SideEffectsOnly("this")
  public boolean remove(@Shrinkable LinkedHashKeyedSet<K, V> this, Object o) {
    return theValues.remove(o);
  }

  @Override
  @SideEffectsOnly("this")
  public boolean addAll(@Growable LinkedHashKeyedSet<K, V> this, Collection<? extends V> c) {
    boolean changed = false;
    for (V o : c) {
      changed |= add(o);
    }
    return changed;
  }

  @Override
  @SideEffectsOnly("this")
  public void clear(@Shrinkable LinkedHashKeyedSet<K, V> this) {
    theValues.clear();
  }

  @Override
  public Keyer<? extends K, ? super V> getKeyer() {
    return keyer;
  }

  @Override
  public V replace(V v) {
    return theMap.put(keyer.getKeyFor(v), v);
  }

  @Override
  public V lookup(K k) {
    return theMap.get(k);
  }

  // Use inherited equals and hashCode algorithms because
  // those of HashMap.Values are broken!
}
