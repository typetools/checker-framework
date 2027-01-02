// Test case for https://github.com/typetools/checker-framework/issues/8621 .
// Reassigning a map must not leave a `@KeyFor` type that names it unchanged.

import java.util.HashMap;
import java.util.Map;
import org.checkerframework.checker.nullness.qual.KeyFor;

public class KeyForReassignedMap {

  Map<String, Object> f = new HashMap<>();

  // The declared type of the parameter `k` names the parameter `m`.
  void declaredParameterNamesParameter(
      @KeyFor("#2") String k, Map<String, Object> m, Map<String, Object> other) {
    // :: error: [reassignment.invalidates.type]
    m = other;
    m.get(k).toString();
  }

  // The declared type of the parameter `k` names the field `f`.
  void declaredParameterNamesField(@KeyFor("f") String k, Map<String, Object> other) {
    // :: error: [reassignment.invalidates.type]
    f = other;
    f.get(k).toString();
  }

  // The refined type of `k` names `m`.
  void refined(String k, Map<String, Object> m, Map<String, Object> other) {
    if (m.containsKey(k)) {
      m = other;
      // :: error: [dereference.of.nullable]
      m.get(k).toString();
    }
  }

  // The equality must not give `m` or `other` the refined type of `k`, which names the old `m`.
  void equalityWithReassignment(Object k, Map<Object, Object> m, Map<Object, Object> other) {
    if (m.containsKey(k)) {
      if (k == (m = other)) {
        // :: error: [dereference.of.nullable]
        m.get(other).toString();
      }
    }
  }

  // A cast must not hide the reassignment of `m`.
  void equalityWithCastReassignment(
      Object k, Object alias, Map<Object, Object> m, Map<Object, Object> other) {
    if (m.containsKey(k)) {
      if (k == (alias = (Object) (m = other))) {
        // :: error: [dereference.of.nullable]
        m.get(alias).toString();
      }
    }
  }

  Object id(Object o) {
    return o;
  }

  String first(String s, Object o) {
    return s;
  }

  // A method call must not hide the reassignment of `m`.
  void equalityWithReassignmentInArgument(
      Object k, Object alias, Map<Object, Object> m, Map<Object, Object> other) {
    if (m.containsKey(k)) {
      if (k == (alias = id(m = other))) {
        // :: error: [dereference.of.nullable]
        m.get(alias).toString();
      }
    }
  }

  // A conditional expression must not hide the reassignment of `m`.
  void equalityWithReassignmentInConditional(
      boolean b, Object k, Object alias, Map<Object, Object> m, Map<Object, Object> other) {
    if (m.containsKey(k)) {
      if (k == (alias = (b ? (m = other) : other))) {
        // :: error: [dereference.of.nullable]
        m.get(alias).toString();
      }
    }
  }

  <T> T firstOf(T t, Object o) {
    return t;
  }

  // The key's type is a type variable, so the fact that `k` is a key for `m` is not an annotation.
  // The equality must not give `alias` that fact, which names the old `m`.
  <T extends Object> void typeVariableKeyEqualityWithReassignment(
      T k, T alias, Map<T, Object> m, Map<T, Object> other) {
    if (m.containsKey(k)) {
      if (k == (alias = this.<T>firstOf(k, m = other))) {
        // :: error: [dereference.of.nullable]
        m.get(alias).toString();
      }
    }
  }

  // The key's type is a type variable, so the fact that `k` is a key for `m` is not an annotation.
  <T extends Object> void typeVariableKey(T k, Map<T, Object> m, Map<T, Object> other) {
    if (m.containsKey(k)) {
      m = other;
      // :: error: [dereference.of.nullable]
      m.get(k).toString();
    }
  }

  static class Holder {
    static Holder shared = new Holder();

    Map<String, Object> map = new HashMap<>();

    // Side-effect-free, but not deterministic.
    @org.checkerframework.dataflow.qual.SideEffectFree
    Holder next() {
      return shared;
    }

    @org.checkerframework.dataflow.qual.Pure
    Holder self() {
      return this;
    }
  }

  // `next()` is not deterministic, so the assignment might assign a different map than it reads.
  void nondeterministicReceiverSelfAssignment(String k, Holder h) {
    if (h.next().self().map.containsKey(k)) {
      h.next().self().map = h.next().self().map;
      // :: error: [dereference.of.nullable]
      h.next().self().map.get(k).toString();
    }
  }

  // The assignment to `m` removes the fact that `rhs` is a key for `m` from the value of the
  // assignment expression, so `saved` is not known to be a key for the new `m`.  This complements
  // `assignmentKeepsOtherMap` below, which checks that the fact for another map is kept.
  <T extends Map<Object, Object>> void assignmentDropsOldMapFact(T rhs, T m) {
    if (m.containsKey(rhs)) {
      T saved = (m = rhs);
      // :: error: [dereference.of.nullable]
      m.get(saved).toString();
    }
  }

  static class Resource implements AutoCloseable {
    @Override
    public void close() {}
  }

  Map<Resource, Object> resources = new HashMap<>();

  @SuppressWarnings("keyfor:return") // the test does not verify the body
  @KeyFor("this.resources") Resource makeResource(Object o) {
    return new Resource();
  }

  // The lambda expression is in the initializer of the resource `r`, but its body might run after
  // the initializer completes.
  void lambdaInResourceInitializer(Map<Resource, Object> other) {
    try (@KeyFor("this.resources") Resource r =
            makeResource(
                (Runnable)
                    () -> {
                      // :: error: [reassignment.invalidates.type]
                      this.resources = other;
                    })) {
      this.resources.get(r).toString();
    }
  }

  static class StaticMapBase {
    static Map<String, Object> map = new HashMap<>();

    static Map<String, Object> otherMap = new HashMap<>();
  }

  static class StaticMapSub extends StaticMapBase {}

  static class StaticMapHiding extends StaticMapBase {
    // This field hides `StaticMapBase.map`.
    static Map<String, Object> map = new HashMap<>();
  }

  // `StaticMapSub.map` is the field `StaticMapBase.map`, and `k` might not be a key for `other`.
  void inheritedStaticField(@KeyFor("StaticMapBase.map") String k, Map<String, Object> other) {
    // :: error: [reassignment.invalidates.type]
    StaticMapSub.map = other;
  }

  // `StaticMapHiding.map` and `StaticMapBase.map` are different fields.
  void assignedFromHidingStaticField(
      @KeyFor({"StaticMapBase.map", "StaticMapBase.otherMap"}) String k) {
    // :: error: [reassignment.invalidates.type]
    StaticMapBase.otherMap = StaticMapHiding.map;
  }

  // The field `b` of `Inner` is not the field `b` of the enclosing object.
  static class EnclosingMaps {
    Map<String, Object> a = new HashMap<>();
    Map<String, Object> b = new HashMap<>();

    class Inner {
      Map<String, Object> b = new HashMap<>();

      void explicitReceiver(@KeyFor({"EnclosingMaps.this.a", "EnclosingMaps.this.b"}) String k) {
        // :: error: [reassignment.invalidates.type]
        EnclosingMaps.this.a = this.b;
      }

      void implicitReceiver(@KeyFor({"EnclosingMaps.this.a", "EnclosingMaps.this.b"}) String k) {
        // :: error: [reassignment.invalidates.type]
        a = b;
      }
    }
  }

  // `InnerSub` inherits the fields `a` and `b`, so the current object and the enclosing object each
  // have both fields.
  static class EnclosingInheritedMaps {
    static final String ENCLOSING_B = "EnclosingInheritedMaps.this.b";

    Map<String, Object> a = new HashMap<>();
    Map<String, Object> b = new HashMap<>();

    class InnerSub extends EnclosingInheritedMaps {
      Map<String, Object> d = new HashMap<>();

      // `k` is a key for the enclosing object's `b`, but might not be one for the current object's.
      void enclosingKey(@KeyFor({"this.a", "EnclosingInheritedMaps.this.b"}) String k) {
        // :: error: [reassignment.invalidates.type]
        this.a = this.b;
      }

      // The same, where the annotation's argument is a constant.
      void enclosingKeyConstant(@KeyFor({"this.a", ENCLOSING_B}) String k) {
        // :: error: [reassignment.invalidates.type]
        this.a = this.b;
      }

      // The same, where the reassigned variable is a formal parameter.
      void enclosingKeyParameter(
          Map<String, Object> m, @KeyFor({"#1", "EnclosingInheritedMaps.this.b"}) String k) {
        // :: error: [reassignment.invalidates.type]
        m = this.b;
      }

      // The refined type of `k` names the enclosing object's `b`.
      void enclosingKeyRefined(@KeyFor("this.a") String k) {
        if (EnclosingInheritedMaps.this.b.containsKey(k)) {
          // :: error: [reassignment.invalidates.type]
          this.a = this.b;
        }
      }

      // `k` is a key for the current object's `b`, so this must be accepted.
      void currentKey(@KeyFor({"this.a", "this.b"}) String k) {
        this.a = this.b;
        this.a.get(k).toString();
      }

      // The same, with implicit receivers.
      void currentKeyImplicitReceiver(@KeyFor({"a", "b"}) String k) {
        a = b;
        a.get(k).toString();
      }

      // The enclosing object has no field `d`, so "this.d" can only be the current object's field.
      void unambiguousKey(@KeyFor({"this.a", "this.d", "EnclosingInheritedMaps.this.b"}) String k) {
        this.a = this.d;
        this.a.get(k).toString();
      }

      // The same, where the fact about `d` is a refinement.
      void unambiguousKeyRefined(@KeyFor("this.a") String k) {
        if (this.d.containsKey(k)) {
          this.a = this.d;
          this.a.get(k).toString();
        }
      }
    }
  }

  //
  // Reassignments that must be accepted
  //

  // `StaticMapSub.map` is the field `StaticMapBase.map`, and `k` is a key for the new value.
  void inheritedStaticFieldKeyForNewValue(
      @KeyFor({"StaticMapBase.map", "#2"}) String k, Map<String, Object> replacement) {
    StaticMapSub.map = replacement;
    StaticMapBase.map.get(k).toString();
  }

  // The same, where the new value is also an inherited static field.
  void inheritedStaticFieldKeyForInheritedNewValue(
      @KeyFor({"StaticMapBase.map", "StaticMapBase.otherMap"}) String k) {
    StaticMapSub.map = StaticMapSub.otherMap;
    StaticMapBase.map.get(k).toString();
  }

  // The assigned field hides the one that the declared type names.
  void hidingStaticFieldIsUnrelated(
      @KeyFor("StaticMapBase.map") String k, Map<String, Object> other) {
    StaticMapHiding.map = other;
    StaticMapBase.map.get(k).toString();
  }

  // The resource `r` has no value yet when its initializer reassigns the map.
  void reassignmentInResourceInitializer(Map<Resource, Object> other) {
    try (@KeyFor("this.resources") Resource r = makeResource(this.resources = other)) {
      this.resources.get(r).toString();
    }
  }

  // No declared type names `other`.
  void declaredTypeNamesOtherMap(
      @KeyFor("#2") String k, Map<String, Object> m, Map<String, Object> other) {
    other = new HashMap<>();
    m.get(k).toString();
  }

  // A self-assignment does not change the value.
  void selfAssignment(@KeyFor("#2") String k, Map<String, Object> m) {
    m = m;
    m.get(k).toString();
  }

  // `k` is a key for `other`, so it is still a key for `m` after `m = other`.
  void keyForNewValue(
      @KeyFor({"#2", "#3"}) String k, Map<String, Object> m, Map<String, Object> other) {
    m = other;
    m.get(k).toString();
  }

  // A refined type that names a different map survives the reassignment.
  void refinedForOtherMap(String k, Map<String, Object> m, Map<String, Object> other) {
    if (m.containsKey(k)) {
      other = new HashMap<>();
      m.get(k).toString();
    }
  }

  // The same, where the key's type is a type variable.
  <T extends Object> void typeVariableKeyForOtherMap(T k, Map<T, Object> m, Map<T, Object> other) {
    if (m.containsKey(k)) {
      other = new HashMap<>();
      m.get(k).toString();
    }
  }

  // The key's type is a type variable, so the facts that `k` is a key for `m` and for `other` are
  // not annotations.  The reassignment of `m` removes the first fact but keeps the second.
  <T extends Object> void typeVariableKeyForBothMaps(
      T k, Map<T, Object> m, Map<T, Object> other, Map<T, Object> replacement) {
    if (m.containsKey(k) && other.containsKey(k)) {
      m = replacement;
      other.get(k).toString();
      // :: error: [dereference.of.nullable]
      m.get(k).toString();
    }
  }

  // The assignment to `m` removes the fact that `rhs` is a key for `m` from the value of the
  // assignment expression, but keeps the fact that it is a key for `other`.
  <T extends Map<Object, Object>> void assignmentKeepsOtherMap(
      T rhs, T m, Map<Object, Object> other) {
    if (m.containsKey(rhs) && other.containsKey(rhs)) {
      other.get(m = rhs).toString();
    }
  }

  // The same, but checking that the value of the assignment expression loses the fact that `rhs`
  // is a key for the old `m`.
  <T extends Map<Object, Object>> void assignmentLosesReassignedMap(
      T rhs, T m, Map<Object, Object> other) {
    if (m.containsKey(rhs) && other.containsKey(rhs)) {
      T saved = (m = rhs);
      // :: error: [dereference.of.nullable]
      m.get(saved).toString();
    }
  }

  // The operand of the equality test reassigns `m`, so the equality gives `alias` the fact that `k`
  // is a key for `other`, but not the fact that it is a key for `m`.
  void equalityKeepsKeyForUnchangedMap(
      String k,
      String alias,
      Map<String, Object> m,
      Map<String, Object> other,
      Map<String, Object> replacement) {
    if (m.containsKey(k) && other.containsKey(k)) {
      if (k == (alias = first("a", m = replacement))) {
        @KeyFor("other") String copy = alias;
        // :: error: [dereference.of.nullable]
        m.get(alias).toString();
      }
    }
  }

  // A self-assignment within an operand of an equality test does not change `m`, so the equality
  // gives `alias` the refined type of `k`.
  void equalityWithSelfAssignment(String k, String alias, Map<String, Object> m) {
    if (m.containsKey(k)) {
      if (k == (alias = first("a", m = m))) {
        m.get(alias).toString();
      }
    }
  }

  @KeyFor("#1") String pick(Map<String, Object> m, @KeyFor("#1") String key, String unused) {
    return key;
  }

  // The comparison reads `x` before the right operand reassigns it, so the equality must not give
  // the new value of `x` the type of the right operand.
  void comparisonReassignsDestination(Map<String, Object> m, @KeyFor("#1") String key, String x) {
    if (x == pick(m, key, x = "missing")) {
      // :: error: [dereference.of.nullable]
      m.get(x).toString();
    }
  }
}
