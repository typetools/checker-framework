// A call `super.containsKey(k)` makes `k` a key for the map that the caller calls `this`, because
// `super` and `this` denote the same object.

import java.util.HashMap;
import org.checkerframework.checker.nullness.qual.KeyFor;
import org.checkerframework.checker.nullness.qual.Nullable;

public class KeyForSuperReceiver extends HashMap<String, Object> {

  @Override
  public Object get(@Nullable Object key) {
    if (super.containsKey(key)) {
      return super.get(key);
    }
    return "";
  }

  Object superContainsThisGet(String key) {
    if (super.containsKey(key)) {
      return this.get(key);
    }
    return "";
  }

  Object thisContainsSuperGet(String key) {
    if (this.containsKey(key)) {
      return super.get(key);
    }
    return "";
  }

  Object keyForSuperSuperGet(@KeyFor("super") String key) {
    return super.get(key);
  }

  Object keyForThisSuperGet(@KeyFor("this") String key) {
    return super.get(key);
  }

  Object superGetWithoutContainsKey(String key) {
    // :: error: (return)
    return super.get(key);
  }
}
