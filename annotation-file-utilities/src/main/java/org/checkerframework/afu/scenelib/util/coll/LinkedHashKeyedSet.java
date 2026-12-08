package org.checkerframework.afu.scenelib.util.coll;

import java.util.AbstractSet;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import org.checkerframework.checker.collectionownership.qual.NotOwningCollection;
import org.checkerframework.checker.mustcall.qual.NotOwning;
import org.checkerframework.checker.nullness.qual.NonNull;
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
  private final LinkedHashMap<K, V> theMap = new LinkedHashMap<>();

  /** The values in the set. Implemented as a view into the map. */
  final Collection<V> theValues = theMap.values();

  /**
   * Constructs a {@link LinkedHashKeyedSet} that uses the given {@link Keyer} to obtain keys for
   * elements.
   */
  public LinkedHashKeyedSet(Keyer<? extends K, ? super V> keyer) {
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

  private class KeyedSetIterator implements Iterator<V> {
    private final Iterator<V> itr = theValues.iterator();

    @Override
    public boolean hasNext() {
      return itr.hasNext();
    }

    @Override
    @SideEffectsOnly("this")
    public @NotOwning V next() {
      return itr.next();
    }

    @Override
    @SideEffectsOnly("this")
    public void remove() {
      itr.remove();
    }

    KeyedSetIterator() {}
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
  private boolean checkAdd(
      @NotOwningCollection LinkedHashKeyedSet<K, V> this, int behavior, @NonNull V old) {
    return switch (behavior) {
      case REPLACE -> {
        // The caller of `add` receives `old`, and with it the ownership of `old`.
        theValues.remove(old);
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

  // The return type is (by default) @Owning.  That is correct when REPLACE removes the returned
  // element from the set.  It is conservative under IGNORE, when the returned element remains in
  // the set; @NotOwning would be unsound under REPLACE.  It is also conservative when the returned
  // element is identical to `o`:  REPLACE removes it and then reinserts it, so it remains in the
  // set, but the set does not own its elements (the receiver is @NotOwningCollection), and the
  // caller, which passed `o`, already holds the obligation for it.  The signature cannot express
  // ownership that depends on the behavior arguments or on the identity of the result.
  // This method is deliberately not annotated @CreatesCollectionObligation:  the set never takes
  // ownership of `o`, which it might not store (under IGNORE), so the caller keeps the obligation
  // for `o`.
  @Override
  public V add(
      @NotOwningCollection LinkedHashKeyedSet<K, V> this,
      V o,
      int conflictBehavior,
      int equalBehavior) {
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
  public boolean add(V o) {
    return add(o, THROW_EXCEPTION, IGNORE) == null;
  }

  @Override
  @SideEffectsOnly("this")
  public boolean remove(Object o) {
    return theValues.remove(o);
  }

  @Override
  @SideEffectsOnly("this")
  public boolean addAll(Collection<? extends V> c) {
    boolean changed = false;
    for (V o : c) {
      changed |= add(o);
    }
    return changed;
  }

  @Override
  @SideEffectsOnly("this")
  public void clear() {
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
