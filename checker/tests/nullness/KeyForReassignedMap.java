// Test case for https://github.com/typetools/checker-framework/issues/8621 .
// Reassigning a map must not leave a `@KeyFor` type that names it unchanged.

import java.util.HashMap;
import java.util.Map;

public class KeyForReassignedMap {

  Map<String, Object> f = new HashMap<>();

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

  //
  // Reassignments that must be accepted
  //

  // A refined type that names a different map survives the reassignment.
  void refinedForOtherMap(String k, Map<String, Object> m, Map<String, Object> other) {
    if (m.containsKey(k)) {
      other = new HashMap<>();
      m.get(k).toString();
    }
  }
}
