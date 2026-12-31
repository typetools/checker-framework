// A call `super.containsKey(k)` makes `k` a key for the map that the caller calls `this`, because
// `super` and `this` denote the same object.

import java.util.HashMap;
import java.util.Map;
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

  // At a call on the caller's own `this`, `@KeyFor("this")` and `@KeyFor("super")` are
  // interchangeable.

  void needKeyForSuper(@KeyFor("super") String key) {}

  void needKeyForThis(@KeyFor("this") String key) {}

  void keyForThisToKeyForSuper(@KeyFor("this") String key) {
    this.needKeyForSuper(key);
    needKeyForSuper(key);
  }

  void keyForSuperToKeyForThis(@KeyFor("super") String key) {
    this.needKeyForThis(key);
    needKeyForThis(key);
  }

  void keyForSuperToKeyForSuper(@KeyFor("super") String key) {
    this.needKeyForSuper(key);
  }
}

// A class that does not override `get`, so `this.get` returns the map's value type, which is
// nullable.
class KeyForSuperReceiverThisGet extends HashMap<String, @Nullable Object> {
  Object nullableValuesKeyForSuper(@KeyFor("super") String key) {
    // :: error: (return)
    return this.get(key);
  }
}

class KeyForSuperReceiverThisGetNonNull extends HashMap<String, Object> {
  Object keyForSuperThisGet(@KeyFor("super") String key) {
    return this.get(key);
  }

  Object keyForSuperImplicitGet(@KeyFor("super") String key) {
    return get(key);
  }

  Object keyForThisSuperGet(@KeyFor("this") String key) {
    return super.get(key);
  }

  Object keyForOtherThisGet(KeyForSuperReceiverThisGetNonNull other, @KeyFor("#1") String key) {
    // :: error: (return)
    return this.get(key);
  }
}

// A key for `super.map` is a key for the map that `super.map.get` looks up.
class KeyForSuperFieldBase {
  Map<String, Object> map = new HashMap<>();
}

class KeyForSuperField extends KeyForSuperFieldBase {
  Object keyForSuperFieldSuperGet(@KeyFor("super.map") String key) {
    return super.map.get(key);
  }

  Object containsKeySuperFieldSuperGet(String key) {
    if (super.map.containsKey(key)) {
      return super.map.get(key);
    }
    return "";
  }
}

// A field `map` that hides the superclass's `map` is a different map.
class KeyForSuperFieldHidden extends KeyForSuperFieldBase {
  Map<String, Object> map = new HashMap<>();

  Object keyForSuperFieldThisGet(@KeyFor("super.map") String key) {
    // :: error: (return)
    return this.map.get(key);
  }

  Object keyForThisFieldSuperGet(@KeyFor("this.map") String key) {
    // :: error: (return)
    return super.map.get(key);
  }

  Object containsKeySuperFieldThisGet(String key) {
    if (super.map.containsKey(key)) {
      // :: error: (return)
      return this.map.get(key);
    }
    return "";
  }

  Object keyForSuperFieldSuperGet(@KeyFor("super.map") String key) {
    return super.map.get(key);
  }

  // At a call on another instance, `super.map` cannot be written in terms of the receiver, because
  // `other.map` is the hiding field.

  Object keyForHidingFieldOnOther(KeyForSuperFieldHidden other, @KeyFor("#1.map") String key) {
    // :: error: (argument)
    return other.keyForSuperFieldSuperGet(key);
  }

  // This uses `containsKey` rather than `@KeyFor("#1.map")`, because a Java expression cannot
  // access a field of an expression whose type is a type variable.
  <T extends KeyForSuperFieldHidden> Object containsKeyHidingFieldOnTypeVariable(
      T other, String key) {
    if (other.map.containsKey(key)) {
      // :: error: (argument)
      return other.keyForSuperFieldSuperGet(key);
    }
    return "";
  }

  Object keyForSuperFieldOnThis(@KeyFor("super.map") String key) {
    return this.keyForSuperFieldSuperGet(key);
  }
}

// In this class, `super.map` is the field that hides the one that `super.map` denotes in the
// superclass.
class KeyForSuperFieldHiddenSub extends KeyForSuperFieldHidden {
  Object keyForHidingFieldOnThis(@KeyFor("super.map") String key) {
    // :: error: (argument)
    return this.keyForSuperFieldSuperGet(key);
  }

  Object keyForHidingFieldOnImplicitThis(@KeyFor("super.map") String key) {
    // :: error: (argument)
    return keyForSuperFieldSuperGet(key);
  }
}

// A class that does not hide `map`, so `other.map` is the field that `super.map` denotes.
class KeyForSuperFieldNotHidden extends KeyForSuperField {
  Object keyForFieldOnOther(KeyForSuperField other, @KeyFor("#1.map") String key) {
    return other.keyForSuperFieldSuperGet(key);
  }

  Object keyForFieldOnThis(@KeyFor("super.map") String key) {
    return this.keyForSuperFieldSuperGet(key);
  }
}

// At a call on an enclosing instance, the callee's `this` and `super` denote the enclosing
// instance, not the caller's `this`.
class KeyForSuperEnclosing extends HashMap<String, Object> {
  void needKeyForSuper(@KeyFor("super") String key) {}

  void needKeyForThis(@KeyFor("this") String key) {}

  class InnerMap extends HashMap<String, Object> {
    void keyForInnerMap(@KeyFor("this") String key) {
      // :: error: (argument)
      KeyForSuperEnclosing.this.needKeyForSuper(key);
      // :: error: (argument)
      needKeyForSuper(key);
      // :: error: (argument)
      KeyForSuperEnclosing.this.needKeyForThis(key);
    }

    Object keyForInnerMapOuterGet(@KeyFor("super") String key) {
      // :: error: (return)
      return KeyForSuperEnclosing.this.get(key);
    }

    Object keyForInnerMapThisGet(@KeyFor("super") String key) {
      return this.get(key);
    }

    Object keyForInnerMapQualifiedThisGet(@KeyFor("super") String key) {
      return InnerMap.this.get(key);
    }

    Object keyForInnerMapSuperGet(@KeyFor("super") String key) {
      return super.get(key);
    }

    Object outerContainsKeyThisGet(String key) {
      if (KeyForSuperEnclosing.this.containsKey(key)) {
        // :: error: (return)
        return this.get(key);
      }
      return "";
    }

    Object outerPutThisGet(String key) {
      KeyForSuperEnclosing.this.put(key, "");
      // :: error: (return)
      return this.get(key);
    }
  }

  // This class is not a map, so there is no other map with which to confuse the enclosing instance.
  class InnerNonMap {
    void keyForEnclosing(String key) {
      if (KeyForSuperEnclosing.this.containsKey(key)) {
        KeyForSuperEnclosing.this.needKeyForSuper(key);
        needKeyForSuper(key);
      }
    }

    Object enclosingContainsKeyEnclosingGet(String key) {
      if (KeyForSuperEnclosing.this.containsKey(key)) {
        return KeyForSuperEnclosing.this.get(key);
      }
      return "";
    }
  }
}

// `super.map` is a field that both the enclosing instance and the inner class's instance have.
class KeyForSuperFieldEnclosing extends KeyForSuperFieldBase {
  void needKeyForSuperField(@KeyFor("super.map") String key) {}

  class Inner extends KeyForSuperFieldBase {
    void keyForInnerField(@KeyFor("super.map") String key) {
      // :: error: (argument)
      KeyForSuperFieldEnclosing.this.needKeyForSuperField(key);
    }
  }
}
