// A static field is not part of any object, even if it is accessed through an expression that
// denotes an object, as in `p.global`.  Therefore, a `@SideEffectsOnly` expression such as `#1`
// does not permit assigning to `p.global`, and a static field is not part of an object that the
// method created.

import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class StaticFieldSeonly {

  static class Node {
    int value;
    Node next;
    static Node global;

    @SideEffectFree
    Node() {}
  }

  static final Node SHARED = new Node();

  static Node staticField;

  Node instanceField;

  @SideEffectsOnly("#1")
  static void writeStaticFieldThroughParameter(Node p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    p.global = SHARED;
  }

  @SideEffectsOnly("#1")
  static void writeThroughStaticFieldThroughParameter(Node p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    p.global.value++;
  }

  @SideEffectsOnly("#1.next")
  static void writeStaticFieldThroughListed(Node p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.global = null;
  }

  @SideEffectsOnly("this")
  void writeStaticFieldThroughThis() {
    // :: error: (purity.incorrect.sideeffectsonly)
    this.staticField = SHARED;
  }

  @SideEffectsOnly("this")
  void writeInstanceFieldThroughThis() {
    this.instanceField = SHARED;
  }

  @SideEffectsOnly("#1")
  static void writeStaticFieldThroughFresh(Node p) {
    Node fresh = new Node();
    // :: error: (purity.incorrect.sideeffectsonly)
    fresh.global = SHARED;
  }

  // Modifying the value of a local variable that always holds null is not a side effect, but a
  // static field accessed through the variable is not part of any object.
  @SideEffectsOnly("#1")
  static void writeStaticFieldThroughNull(Node p) {
    Node n = null;
    // :: error: (purity.incorrect.sideeffectsonly)
    n.global = SHARED;
  }

  @SideEffectsOnly("#1")
  static void writeFieldOfFresh(Node p) {
    Node fresh = new Node();
    fresh.next = SHARED;
  }

  // A static field denotes the same location however it is written.
  @SideEffectsOnly("Node.global")
  static void writeListedStaticFieldThroughParameter(Node p) {
    p.global = SHARED;
  }

  @SideEffectsOnly("Node.global")
  static void writeListedStaticFieldUnqualified() {
    Node.global = SHARED;
  }

  // A static field is reached through the class that declares it.
  @SideEffectsOnly("Node.class")
  static void writeStaticFieldOfListedClass(Node p) {
    Node.global = SHARED;
    p.global = SHARED;
    // `Node.global` now holds `SHARED`, which is not reached through `Node.class`.
    // :: error: (purity.incorrect.sideeffectsonly)
    Node.global.value = 1;
  }

  // The object that a static field holds on entry is reached through the class that declares it.
  @SideEffectsOnly("Node.class")
  static void writeThroughStaticFieldOfListedClass() {
    Node.global.value = 1;
  }

  @SideEffectsOnly("StaticFieldSeonly.class")
  static void writeStaticFieldOfUnlistedClass() {
    // :: error: (purity.incorrect.sideeffectsonly)
    Node.global = SHARED;
  }

  @SideEffectsOnly("#1.global")
  static void writeStaticFieldListedThroughParameter(Node p) {
    Node.global = SHARED;
  }
}
