// A `@SideEffectsOnly` expression such as `#1.next` permits effects on the object that `p.next`
// denotes when the method is called.  If the method assigns to `p.next`, then a write through
// `p.next` might modify another object, which the annotation does not permit modifying.

import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class ReassignedFieldSeonly {

  static class Node {
    int value;
    Node next;
    Node[] children;

    @SideEffectFree
    Node() {}

    @SideEffectFree
    Node(Node next) {
      this.next = next;
    }
  }

  static final Node SHARED = new Node();

  @SideEffectsOnly("#1.next")
  static void reassignThenWrite(Node p) {
    p.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  @SideEffectsOnly("#1.next")
  static void writeOnly(Node p) {
    p.next.value++;
  }

  // Assigning to a listed expression changes its value, which the annotation permits.
  @SideEffectsOnly("#1.next")
  static void reassignOnly(Node p, Node n) {
    p.next = n;
  }

  // A write through the listed expression modifies an object that the method created.
  @SideEffectsOnly("#1.next")
  static void reassignNewThenWrite(Node p) {
    p.next = new Node();
    p.next.value++;
  }

  // A field of the new object might be an object that existed before the call.
  @SideEffectsOnly("#1.next")
  static void reassignNewThenWriteThroughField(Node p) {
    p.next = new Node(SHARED);
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.next.value++;
  }

  @SideEffectsOnly("#1.children")
  static void reassignNewArrayThenWriteThroughElement(Node p) {
    p.children = new Node[] {SHARED};
    p.children[0] = null;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.children[0].value++;
  }

  @SideEffectsOnly("#1.next")
  static void reassignNewThenCall(Node p) {
    p.next = new Node();
    increment(p.next);
  }

  // Assigning a new object to a receiver within the listed expression changes what it denotes.
  @SideEffectsOnly({"#1.next", "#1.next.next"})
  static void reassignReceiverNewThenWrite(Node p) {
    p.next = new Node(SHARED);
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.next.value++;
  }

  @SideEffectsOnly("#1.next")
  static void reassignCastNewThenWrite(Node p) {
    p.next = (Node) new Node();
    p.next.value++;
  }

  @SideEffectsOnly("#1.next")
  static void reassignConditionalNewThenWrite(Node p, boolean b) {
    p.next = b ? new Node() : null;
    if (p.next != null) {
      p.next.value++;
    }
  }

  @SideEffectsOnly("#1.next")
  static void reassignConditionalExistingThenWrite(Node p, boolean b) {
    p.next = b ? new Node() : SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  @SideEffectsOnly("#1.next")
  static void reassignNullThenWrite(Node p) {
    p.next = null;
    if (p.next != null) {
      p.next.value++;
    }
  }

  // The check is flow-insensitive, so the order of the statements does not matter.
  @SideEffectsOnly("#1.next")
  static void writeThenReassign(Node p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
    p.next = SHARED;
  }

  // Assigning to a receiver within the listed expression also changes what it denotes.  The
  // assignment itself modifies `p.next`, which the annotation does not list.
  @SideEffectsOnly("#1.next.next")
  static void reassignReceiverThenWrite(Node p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.next.value++;
  }

  // A call that modifies the listed expression's value modifies another object.
  @SideEffectsOnly("#1.next")
  static void reassignThenCall(Node p) {
    p.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    increment(p.next);
  }

  @SideEffectsOnly("#1")
  static void increment(Node n) {
    n.value++;
  }

  @SideEffectsOnly("#1.children")
  static void reassignArrayThenWrite(Node p) {
    p.children = SHARED.children;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.children[0] = null;
  }

  // A local variable that aliases a listed expression is covered only if the listed expression
  // denotes the same object throughout the method.
  @SideEffectsOnly("#1.next")
  static void writeThroughAlias(Node p) {
    Node alias = p.next;
    alias.value++;
  }

  @SideEffectsOnly("#1.next")
  static void reassignThenWriteThroughAlias(Node p) {
    p.next = SHARED;
    Node alias = p.next;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.value++;
  }

  @SideEffectsOnly("#1.next")
  static void reassignNewThenWriteThroughFieldOfAlias(Node p) {
    p.next = new Node(SHARED);
    Node alias = p.next;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.next.value++;
  }

  // `this` cannot be reassigned, so assigning to one of its fields does not change what it denotes.
  int count;

  @SideEffectsOnly("this")
  void assignField() {
    count = SHARED.value;
    count++;
  }
}
