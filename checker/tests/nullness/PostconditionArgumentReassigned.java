// Test case for an argument that reassigns a variable that a postcondition refers to, as in
// "ensureNext(n, n = m)".  The postcondition describes the original value of n, but after the call,
// n denotes the value of m.

import java.util.Map;
import org.checkerframework.checker.nullness.qual.*;

public class PostconditionArgumentReassigned {

  static class Node {
    @Nullable Node next;

    Node() {}

    @EnsuresNonNull("#1.next")
    Node(Node n, Node m) {
      n.next = new Node();
    }

    @EnsuresNonNull("this.next")
    void ensureNext(Object o) {
      next = new Node();
    }
  }

  static class Holder {
    Node node = new Node();
  }

  @EnsuresNonNull("#1.next")
  static void ensureNext(Node n, Object o) {
    n.next = new Node();
  }

  @EnsuresNonNull("#2.next")
  static void ensureNext2(Object o, Node n) {
    n.next = new Node();
  }

  @EnsuresNonNullIf(expression = "#1.next", result = true)
  static boolean hasNext(Node n, Object o) {
    return n.next != null;
  }

  @EnsuresNonNullIf(expression = "#1.next", result = false)
  static boolean lacksNext(Node n, Object o) {
    return n.next == null;
  }

  // The checker applies a postcondition to the variable if no argument reassigns the variable.

  void noReassignment(Node n, Node m) {
    ensureNext(n, m);
    n.next.toString();
  }

  void reassignUnrelated(Node n, Node m, Node other) {
    ensureNext(n, other = m);
    n.next.toString();
  }

  void selfAssignment(Node n) {
    ensureNext(n, n = n);
    n.next.toString();
  }

  // The argument is evaluated after the assignment.
  void reassignEarlier(Node n, Node m) {
    ensureNext2(n = m, n);
    n.next.toString();
  }

  // Evaluating a lambda expression does not evaluate its body.
  void assignInLambda(Holder h, Node m) {
    Runnable r;
    ensureNext(h.node, r = () -> h.node = m);
    h.node.next.toString();
  }

  // The checker does not apply a postcondition to a variable that a later argument reassigns.

  void reassignArgument(Node n, Node m) {
    ensureNext(n, n = m);
    // :: error: [dereference.of.nullable]
    n.next.toString();
  }

  void reassignArgumentNested(Node n, Node m) {
    ensureNext(n, String.valueOf(n = m));
    // :: error: [dereference.of.nullable]
    n.next.toString();
  }

  void reassignReceiver(Node n, Node m) {
    n.ensureNext(n = m);
    // :: error: [dereference.of.nullable]
    n.next.toString();
  }

  void reassignConstructorArgument(Node n, Node m) {
    new Node(n, n = m);
    // :: error: [dereference.of.nullable]
    n.next.toString();
  }

  void reassignAnonymousClassArgument(Node n, Node m) {
    new Node(n, n = m) {};
    // :: error: [dereference.of.nullable]
    n.next.toString();
  }

  void reassignField(Holder h, Node m) {
    ensureNext(h.node, h.node = m);
    // :: error: [dereference.of.nullable]
    h.node.next.toString();
  }

  // `alias` might be the same object as `h`.
  void reassignFieldOfAlias(Holder h, Holder alias, Node m) {
    ensureNext(h.node, alias.node = m);
    // :: error: [dereference.of.nullable]
    h.node.next.toString();
  }

  void reassignFieldReceiver(Holder h, Holder other) {
    ensureNext(h.node, h = other);
    // :: error: [dereference.of.nullable]
    h.node.next.toString();
  }

  void reassignIndex(Node[] nodes, int i) {
    ensureNext(nodes[i], i++);
    // :: error: [dereference.of.nullable]
    nodes[i].next.toString();
  }

  void reassignConditionalTrue(Node n, Node m) {
    if (hasNext(n, n = m)) {
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
    if (hasNext(n, m)) {
      n.next.toString();
    }
  }

  void reassignConditionalFalse(Node n, Node m) {
    if (!lacksNext(n, n = m)) {
      // :: error: [dereference.of.nullable]
      n.next.toString();
    }
    if (!lacksNext(n, m)) {
      n.next.toString();
    }
  }

  // The checker does not apply a postcondition whose annotation names a variable that a later
  // argument reassigns.

  @EnsuresKeyFor(value = "#1", map = "#2")
  static void ensureKey(String key, Map<String, Integer> map, Object o) {
    map.put(key, 1);
  }

  void keyNoReassignment(String key, Map<String, Integer> map, Object o) {
    ensureKey(key, map, o);
    map.get(key).toString();
  }

  void reassignKey(String key, Map<String, Integer> map, String other) {
    ensureKey(key, map, key = other);
    // :: error: [dereference.of.nullable]
    map.get(key).toString();
  }

  void reassignMap(String key, Map<String, Integer> map, Map<String, Integer> other) {
    ensureKey(key, map, map = other);
    // :: error: [dereference.of.nullable]
    map.get(key).toString();
  }

  // The Map Key Checker treats Map.put and Map.containsKey specially.

  void putNoReassignment(String key, Map<String, Object> map, Object o) {
    map.put(key, o);
    map.get(key).toString();
  }

  void putReassignsKey(String key, Map<String, Object> map, String other) {
    map.put(key, key = other);
    // :: error: [dereference.of.nullable]
    map.get(key).toString();
  }

  void putReassignsMap(String key, Map<String, Object> map, Map<String, Object> other) {
    map.put(key, map = other);
    // :: error: [dereference.of.nullable]
    map.get(key).toString();
  }

  void putKeepsOtherMap(String key, Map<String, Object> map, Map<String, Object> map2, Object o) {
    if (map2.containsKey(key)) {
      map.put(key, o);
      map.get(key).toString();
      map2.get(key).toString();
    }
  }

  // After the call, `key` is a key for `map`, but it might not be a key for the new `map2`.
  void putReassignsOtherMap(
      String key,
      Map<String, Object> map,
      Map<String, Object> map2,
      Map<String, Object> replacement) {
    if (map2.containsKey(key)) {
      map.put(key, map2 = replacement);
      map.get(key).toString();
      // :: error: [dereference.of.nullable]
      map2.get(key).toString();
    }
  }
}
