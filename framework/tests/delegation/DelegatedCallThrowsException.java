import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import org.checkerframework.common.delegation.qual.*;

// :: warning: [delegator.must.override]
public class DelegatedCallThrowsException<K, V> extends IdentityHashMap<K, V> {

  private static final long serialVersionUID = -5147442142854693854L;

  /** The wrapped map. */
  @Delegate private final IdentityHashMap<K, V> map;

  private DelegatedCallThrowsException(IdentityHashMap<K, V> map) {
    this.map = map;
  }

  @Override
  public int size(DelegatedCallThrowsException<K, V> this) {
    return map.size();
  }

  @Override
  public boolean isEmpty(DelegatedCallThrowsException<K, V> this) {
    return map.isEmpty();
  }

  @Override
  public V get(DelegatedCallThrowsException<K, V> this, Object key) {
    return map.get(key);
  }

  @Override
  public boolean containsKey(DelegatedCallThrowsException<K, V> this, Object key) {
    return map.containsKey(key);
  }

  @Override
  public boolean containsValue(DelegatedCallThrowsException<K, V> this, Object value) {
    return map.containsValue(value);
  }

  @Override
  public void putAll(DelegatedCallThrowsException<K, V> this, Map<? extends K, ? extends V> m) {
    throw new UnsupportedOperationException(); // OK
  }

  @Override
  public void clear(DelegatedCallThrowsException<K, V> this) {
    throw (new UnsupportedOperationException("clear")); // OK
  }

  @Override
  public Set<K> keySet(DelegatedCallThrowsException<K, V> this) {
    throw new UnsupportedOperationSubclass(); // OK
  }

  // This method throws a NullPointerException, not an UnsupportedOperationException.
  @Override
  // :: warning: [invalid.delegate]
  public V remove(DelegatedCallThrowsException<K, V> this, Object key) {
    throw (UnsupportedOperationException) null;
  }

  @Override
  // :: warning: [invalid.delegate]
  public V put(DelegatedCallThrowsException<K, V> this, K key, V value) {
    throw new IllegalStateException();
  }

  /** A subclass of UnsupportedOperationException. */
  static class UnsupportedOperationSubclass extends UnsupportedOperationException {
    private static final long serialVersionUID = 1L;
  }
}
