// Viewpoint adaptation represents a map expression as a string.  These are tests of map expressions
// whose string representation at a call site denotes a different map.

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.checkerframework.checker.nullness.qual.EnsuresKeyFor;
import org.checkerframework.checker.nullness.qual.KeyFor;
import org.checkerframework.dataflow.qual.Pure;

class KeyForMisnamedMapBase {
  Map<String, Object> map = new HashMap<>();

  void needKeyForMap(@KeyFor("this.map") String key) {}

  @EnsuresKeyFor(value = "#1", map = "this.map")
  void ensureKeyForMap(String key) {
    map.put(key, "");
  }
}

// This class's field `map` hides the superclass's.
class KeyForMisnamedMapHiding extends KeyForMisnamedMapBase {
  Map<String, Object> map = new HashMap<>();

  List<@KeyFor("super.map") String> superKeys() {
    return new ArrayList<@KeyFor("super.map") String>();
  }

  void addToSuperKeysOfOther(KeyForMisnamedMapHiding other, String key) {
    // :: error: (argument)
    other.superKeys().add(key);
  }

  void readSuperKeysOfOther(KeyForMisnamedMapHiding other) {
    for (String key : other.superKeys()) {
      key.toString();
    }
  }

  void addToSuperKeysOfThis(@KeyFor("super.map") String superKey, @KeyFor("this.map") String key) {
    this.superKeys().add(superKey);
    // :: error: (argument)
    this.superKeys().add(key);
  }

  // In the superclass, `this.map` denotes the field that this class calls `super.map`.

  void keyForSuperMap(@KeyFor("super.map") String key) {
    super.needKeyForMap(key);
    this.needKeyForMap(key);
    needKeyForMap(key);
  }

  void keyForThisMap(@KeyFor("this.map") String key) {
    // :: error: (argument)
    super.needKeyForMap(key);
    // :: error: (argument)
    this.needKeyForMap(key);
    // :: error: (argument)
    needKeyForMap(key);
  }

  Object superEnsuresSuperMap(String key) {
    super.ensureKeyForMap(key);
    return super.map.get(key);
  }

  Object superEnsuresNotThisMap(String key) {
    super.ensureKeyForMap(key);
    // :: error: (return)
    return this.map.get(key);
  }

  Object implicitThisEnsuresNotThisMap(String key) {
    ensureKeyForMap(key);
    // :: error: (return)
    return this.map.get(key);
  }

  class Inner extends KeyForMisnamedMapHiding {
    // `super.map` is a field of this object, not of the enclosing instance.
    void keyForSuperMapOnOuter(@KeyFor("super.map") String key) {
      // :: error: (argument)
      KeyForMisnamedMapHiding.this.needKeyForMap(key);
    }
  }

  // The enclosing class is a subtype of this class's superclass, but this class has no enclosing
  // instance.
  static class StaticNested extends KeyForMisnamedMapBase {
    Map<String, Object> map = new HashMap<>();

    void keyForSuperMap(@KeyFor("super.map") String key) {
      super.needKeyForMap(key);
      needKeyForMap(key);
    }

    void keyForThisMap(@KeyFor("this.map") String key) {
      // :: error: (argument)
      super.needKeyForMap(key);
      // :: error: (argument)
      needKeyForMap(key);
    }

    Object superEnsuresSuperMap(String key) {
      super.ensureKeyForMap(key);
      return super.map.get(key);
    }
  }
}

// This class does not hide `map`.
class KeyForMisnamedMapNotHiding extends KeyForMisnamedMapBase {
  void keyForThisMap(@KeyFor("this.map") String key) {
    super.needKeyForMap(key);
    this.needKeyForMap(key);
  }
}

// In a contract of a constructor, `this` and `super` denote the new object.
class KeyForMisnamedMapConstructor extends HashMap<String, Object> {
  KeyForMisnamedMapConstructor() {}

  KeyForMisnamedMapConstructor(@KeyFor("super") String key) {}

  @SuppressWarnings("nullness:method.invocation") // `put` does not depend on uninitialized fields
  @EnsuresKeyFor(value = "#1", map = "super")
  KeyForMisnamedMapConstructor(String key, int i) {
    super.put(key, "");
  }

  KeyForMisnamedMapConstructor(Map<String, Object> m, @KeyFor("#1") String key) {}

  KeyForMisnamedMapConstructor(int i, @KeyFor("this") String key) {}
}

class KeyForMisnamedMapConstructorCaller extends HashMap<String, Object> {
  Map<String, Object> map = new HashMap<>();

  void keyForThis(@KeyFor("this") String key) {
    // :: error: (argument)
    new KeyForMisnamedMapConstructor(key);
    // :: error: (argument)
    new KeyForMisnamedMapConstructor(key) {};
    // :: error: (argument)
    new KeyForMisnamedMapConstructor(0, key);
  }

  void keyForSuper(@KeyFor("super") String key) {
    // :: error: (argument)
    new KeyForMisnamedMapConstructor(key);
  }

  Object constructorEnsures(String key) {
    new KeyForMisnamedMapConstructor(key, 0);
    // :: error: (return)
    return super.get(key);
  }

  void keyForArgument(@KeyFor("this") String key, @KeyFor("this.map") String mapKey) {
    new KeyForMisnamedMapConstructor(this, key);
    new KeyForMisnamedMapConstructor(this.map, mapKey);
  }
}

class KeyForMisnamedMapSuperArgument extends KeyForMisnamedMapBase {
  void keyForSuperArgument(@KeyFor("super.map") String key) {
    new KeyForMisnamedMapConstructor(super.map, key);
  }
}

class KeyForMisnamedMapOverloadBase {
  Map<String, Object> baseMap = new HashMap<>();

  @Pure
  final Map<String, Object> pick(Object selector) {
    return baseMap;
  }

  @Pure
  Map<String, Object> overridden(Object selector) {
    return baseMap;
  }

  @Pure
  Object selector() {
    return "";
  }

  void needThisPick(String selector, @KeyFor("this.pick(#1)") String key) {}

  void needThisPickNested(@KeyFor("this.pick(this.selector())") String key) {}

  void needThisOverridden(String selector, @KeyFor("this.overridden(#1)") String key) {}
}

// The method `pick(String)` overloads the superclass's `pick(Object)`.
class KeyForMisnamedMapOverload extends KeyForMisnamedMapOverloadBase {
  Map<String, Object> childMap = new HashMap<>();

  @Pure
  Map<String, Object> pick(String selector) {
    return childMap;
  }

  @Override
  @Pure
  Map<String, Object> overridden(Object selector) {
    return childMap;
  }

  void needSuperPick(String selector, @KeyFor("super.pick(#1)") String key) {}

  void keyForOverloadOnSuper(String selector, @KeyFor("this.pick(#1)") String key) {
    // :: error: (argument)
    super.needThisPick(selector, key);
    // :: error: (argument)
    this.needThisPick(selector, key);
  }

  void keyForOverloadOnOther(
      KeyForMisnamedMapOverload other, String selector, @KeyFor("#1.pick(#2)") String key) {
    // :: error: (argument)
    other.needSuperPick(selector, key);
    // :: error: (argument)
    other.needThisPick(selector, key);
  }

  void keyForSuperPickOnThis(String selector, @KeyFor("super.pick(#1)") String key) {
    this.needSuperPick(selector, key);
  }

  // Because of this covariant return type, `pick(selector())` is a call of `pick(String)` in this
  // class, but a call of `pick(Object)` in the superclass.
  @Override
  @Pure
  String selector() {
    return "";
  }

  void keyForNestedOverload(@KeyFor("this.pick(this.selector())") String key) {
    // :: error: (argument)
    super.needThisPickNested(key);
    // :: error: (argument)
    this.needThisPickNested(key);
  }

  void keyForNestedOverloadOnOther(
      KeyForMisnamedMapOverload other, @KeyFor("#1.pick(#1.selector())") String key) {
    // :: error: (argument)
    other.needThisPickNested(key);
  }

  // A call on the superclass's `this` dispatches to the overriding method.
  void keyForOverridingMethod(String selector, @KeyFor("this.overridden(#1)") String key) {
    super.needThisOverridden(selector, key);
    this.needThisOverridden(selector, key);
  }

  void keyForOverridingMethodOnOther(
      KeyForMisnamedMapOverload other, String selector, @KeyFor("#1.overridden(#2)") String key) {
    other.needThisOverridden(selector, key);
  }
}

// This class does not overload `pick`.
class KeyForMisnamedMapNoOverload extends KeyForMisnamedMapOverloadBase {
  void needSuperPick(String selector, @KeyFor("super.pick(#1)") String key) {}

  void keyForPick(String selector, @KeyFor("this.pick(#1)") String key) {
    super.needThisPick(selector, key);
    this.needThisPick(selector, key);
  }

  void keyForPickOnOther(
      KeyForMisnamedMapNoOverload other, String selector, @KeyFor("#1.pick(#2)") String key) {
    other.needSuperPick(selector, key);
    other.needThisPick(selector, key);
  }

  void keyForNestedPick(@KeyFor("this.pick(this.selector())") String key) {
    super.needThisPickNested(key);
    this.needThisPickNested(key);
  }
}

// In this class, `selector()` and `selectorField` have type `List<T>`.
class KeyForMisnamedMapGenericBase<T> {
  Map<String, Object> baseMap = new HashMap<>();

  List<T> selectorField = new ArrayList<>();

  @Pure
  List<T> selector() {
    return selectorField;
  }

  @Pure
  Map<String, Object> pick(Object selector) {
    return baseMap;
  }

  class Inner {
    Inner(@KeyFor("pick(selector())") String key) {}

    Inner(int i, @KeyFor("pick(selectorField)") String key) {}
  }
}

// In this class, `selector()` and `selectorField` have type `List<String>`, so passing either one
// to `pick` selects the overload that this class declares.
class KeyForMisnamedMapGenericOverload extends KeyForMisnamedMapGenericBase<String> {
  Map<String, Object> childMap = new HashMap<>();

  @Pure
  Map<String, Object> pick(Collection<String> selector) {
    return childMap;
  }

  void keyForNestedCall(@KeyFor("this.pick(this.selector())") String key) {
    // :: error: (argument)
    new Inner(key);
  }

  void keyForNestedField(@KeyFor("this.pick(this.selectorField)") String key) {
    // :: error: (argument)
    new Inner(0, key);
  }
}

// This class does not overload `pick`.
class KeyForMisnamedMapGenericNoOverload extends KeyForMisnamedMapGenericBase<String> {
  void keyForNestedCall(@KeyFor("this.pick(this.selector())") String key) {
    new Inner(key);
  }

  void keyForNestedField(@KeyFor("this.pick(this.selectorField)") String key) {
    new Inner(0, key);
  }
}

class KeyForMisnamedMapSuperCallBase {
  Map<String, Object> map = new HashMap<>();

  Object selector = "";

  @Pure
  Map<String, Object> pick(Object selector) {
    return map;
  }
}

// At a call on another instance, no expression denotes the result of a call on the callee's `super`
// of an overridable method.
class KeyForMisnamedMapSuperCall extends KeyForMisnamedMapSuperCallBase {
  void needSuperPick(@KeyFor("super.pick(super.selector)") String key) {}

  List<@KeyFor("super.pick(super.selector)") String> superPickKeys() {
    return new ArrayList<@KeyFor("super.pick(super.selector)") String>();
  }

  void keyForSuperPickOnOther(
      KeyForMisnamedMapSuperCall other, @KeyFor("super.pick(#1.selector)") String key) {
    // :: error: (argument)
    other.needSuperPick(key);
  }

  void keyForSuperPickOnThis(@KeyFor("super.pick(super.selector)") String key) {
    this.needSuperPick(key);
    needSuperPick(key);
  }

  void addToSuperPickKeysOfOther(KeyForMisnamedMapSuperCall other, String key) {
    // :: error: (argument)
    other.superPickKeys().add(key);
  }
}

// A misnamed map expression in a return type does not affect the other map expressions.
class KeyForMisnamedMapReturnBase {
  Map<String, Object> map = new HashMap<>();

  @KeyFor({"#1", "this.map"}) String commonKey(Map<String, Object> m) {
    throw new Error();
  }
}

// This class's field `map` hides the superclass's.
class KeyForMisnamedMapReturnHiding extends KeyForMisnamedMapReturnBase {
  Map<String, Object> map = new HashMap<>();

  Object keyForArgument(KeyForMisnamedMapReturnHiding other, Map<String, Object> m) {
    String key = other.commonKey(m);
    return m.get(key);
  }

  Object notKeyForHidingField(KeyForMisnamedMapReturnHiding other, Map<String, Object> m) {
    String key = other.commonKey(m);
    // :: error: (return)
    return other.map.get(key);
  }
}

class KeyForMisnamedMapHolder {
  Map<String, Object> map = new HashMap<>();
}

// This class's field `map` hides the superclass's.
class KeyForMisnamedMapHidingHolder extends KeyForMisnamedMapHolder {
  Map<String, Object> map = new HashMap<>();
}

class KeyForMisnamedMapNonHidingHolder extends KeyForMisnamedMapHolder {}

class KeyForMisnamedMapHolderBase {
  KeyForMisnamedMapHolder[] holders = {new KeyForMisnamedMapHolder()};

  @Pure
  KeyForMisnamedMapHolder holder() {
    return holders[0];
  }

  @Pure
  KeyForMisnamedMapHolder[] holderArray() {
    return holders;
  }

  void needHolderMap(@KeyFor("this.holder().map") String key) {}

  void needHolderArrayMap(@KeyFor("this.holderArray()[0].map") String key) {}

  class Inner {
    Inner(@KeyFor("holder().map") String key) {}
  }
}

// The covariant return types change which field `holder().map` denotes.
class KeyForMisnamedMapCovariantHiding extends KeyForMisnamedMapHolderBase {
  KeyForMisnamedMapHidingHolder[] hidingHolders = {new KeyForMisnamedMapHidingHolder()};

  @Override
  @Pure
  KeyForMisnamedMapHidingHolder holder() {
    return hidingHolders[0];
  }

  @Override
  @Pure
  KeyForMisnamedMapHidingHolder[] holderArray() {
    return hidingHolders;
  }

  void keyForHidingField(@KeyFor("this.holder().map") String key) {
    // :: error: (argument)
    super.needHolderMap(key);
    // :: error: (argument)
    this.needHolderMap(key);
    // :: error: (argument)
    needHolderMap(key);
  }

  void keyForHidingFieldOnOther(
      KeyForMisnamedMapCovariantHiding other, @KeyFor("#1.holder().map") String key) {
    // :: error: (argument)
    other.needHolderMap(key);
  }

  void keyForHidingFieldOfElement(@KeyFor("this.holderArray()[0].map") String key) {
    // :: error: (argument)
    super.needHolderArrayMap(key);
  }

  void keyForHidingFieldAtConstructor(@KeyFor("this.holder().map") String key) {
    // :: error: (argument)
    new Inner(key);
    // :: error: (argument)
    this.new Inner(key);
  }
}

// The covariant return type does not change which field `holder().map` denotes.
class KeyForMisnamedMapCovariantNotHiding extends KeyForMisnamedMapHolderBase {
  KeyForMisnamedMapNonHidingHolder nonHidingHolder = new KeyForMisnamedMapNonHidingHolder();

  @Override
  @Pure
  KeyForMisnamedMapNonHidingHolder holder() {
    return nonHidingHolder;
  }

  void keyForSameField(@KeyFor("this.holder().map") String key) {
    super.needHolderMap(key);
    this.needHolderMap(key);
    new Inner(key);
    this.new Inner(key);
  }

  void keyForSameFieldOnOther(
      KeyForMisnamedMapCovariantNotHiding other, @KeyFor("#1.holder().map") String key) {
    other.needHolderMap(key);
  }
}

// In a contract of a constructor of an inner class, a call of an enclosing class's method does not
// refer to the new object.
class KeyForMisnamedMapEnclosingMethod {
  Map<String, Object> map = new HashMap<>();

  @Pure
  Map<String, Object> outerMap() {
    return map;
  }

  class Inner {
    Inner(@KeyFor("outerMap()") String key) {}

    Inner(int i, @KeyFor("innerMap()") String key) {}

    @Pure
    Map<String, Object> innerMap() {
      return map;
    }
  }

  void keyForOuterMap(@KeyFor("this.outerMap()") String key) {
    new Inner(key);
    // :: error: (argument)
    new Inner(0, key);
  }

  void keyForOuterMapOfOther(
      KeyForMisnamedMapEnclosingMethod other, @KeyFor("#1.outerMap()") String key) {
    other.new Inner(key);
    // :: error: (argument)
    new Inner(key);
  }
}

// In a contract of a constructor of an inner class, a field of an enclosing class does not refer to
// the new object.
class KeyForMisnamedMapEnclosingField {
  Map<String, Object> map = new HashMap<>();

  class Inner {
    Inner(@KeyFor("map") String key) {}

    @EnsuresKeyFor(value = "#1", map = "map")
    Inner(String key, int i) {
      map.put(key, "");
    }
  }

  class Sibling {
    void keyForEnclosingField(@KeyFor("map") String key) {
      new Inner(key);
    }
  }
}

// This class's field `map` hides the superclass's.
class KeyForMisnamedMapEnclosingFieldHiding extends KeyForMisnamedMapEnclosingField {
  Map<String, Object> map = new HashMap<>();

  void keyForThisMap(@KeyFor("this.map") String key) {
    // :: error: (argument)
    new Inner(key);
    // :: error: (argument)
    this.new Inner(key);
  }

  void keyForSuperMap(@KeyFor("super.map") String key) {
    this.new Inner(key);
  }

  Object constructorEnsuresNotThisMap(String key) {
    new Inner(key, 0);
    // :: error: (return)
    return this.map.get(key);
  }
}

// This class does not hide `map`.
class KeyForMisnamedMapEnclosingFieldNotHiding extends KeyForMisnamedMapEnclosingField {
  void keyForThisMap(@KeyFor("this.map") String key) {
    new Inner(key);
    this.new Inner(key);
  }

  Object constructorEnsuresThisMap(String key) {
    new Inner(key, 0);
    return this.map.get(key);
  }
}
