import java.util.IdentityHashMap;
import org.checkerframework.common.delegation.qual.*;

// :: warning: [delegator.must.override]
public class InvalidDelegateTest<K, V> extends IdentityHashMap<K, V> {

  @Delegate public IdentityHashMap<K, V> map;

  @Override
  public boolean isEmpty() {
    return this.map.isEmpty(); // OK
  }

  @Override
  public int size() {
    return map.size(); // OK
  }

  @Override
  public V get(Object key) {
    return (map.get(key)); // OK
  }

  // The checker cannot see whether a native method delegates.
  @Override
  // :: warning: [invalid.delegate]
  public native V remove(Object key);

  @Override
  // :: warning: [invalid.delegate]
  public boolean containsKey(Object key) {
    return true;
  }

  // This method overrides IdentityHashMap.containsValue even though it is not annotated with
  // @Override, so the Delegation Checker checks it.
  // :: warning: [invalid.delegate]
  public boolean containsValue(Object value) {
    int x = 3;
    return map.containsValue(value);
  }
}
