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
      // `this.get` returns non-null regardless of its argument, so check the refinement directly.
      @KeyFor("this") String checkedKey = key;
      return this.get(checkedKey);
    }
    return "";
  }

  // The override of `get` above has a non-null return type, so the method above would type-check
  // even without the key fact.  This method requires the key fact itself.
  void superContainsKeyForThis(String key) {
    if (super.containsKey(key)) {
      @KeyFor("this") String k = key;
    }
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

  // At a call on another instance, the callee's `super` denotes that instance, not the caller's
  // `this`.  A key for the caller's map need not be a key for the other instance's map.

  Object keyForSuperOnOther(KeyForSuperReceiver other, @KeyFor("super") String key) {
    // :: error: (argument)
    return other.keyForSuperSuperGet(key);
  }

  Object keyForThisOnOther(KeyForSuperReceiver other, @KeyFor("this") String key) {
    // :: error: (argument)
    return other.keyForSuperSuperGet(key);
  }

  Object keyForOtherOnOther(KeyForSuperReceiver other, @KeyFor("#1") String key) {
    return other.keyForSuperSuperGet(key);
  }

  Object keyForSuperOnThis(@KeyFor("super") String key) {
    return this.keyForSuperSuperGet(key);
  }
}
