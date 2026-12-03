// A `@SideEffectsOnly` expression such as `#1.next` permits effects on the object that `p.next`
// denotes when the method is called.  After the method assigns to the formal parameter `p`, the
// expression `p.next` might denote another object, which the annotation does not permit modifying.

import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class ReassignedParameterSeonly {

  static class Node {
    int value;
    Node next;

    @SideEffectFree
    Node() {}
  }

  @SideEffectsOnly("#1.next")
  static void reassignParameterThenWrite(Node p, Node q) {
    p = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  @SideEffectsOnly("#1.next")
  static void writeThenReassignParameter(Node p, Node q) {
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
    p = q;
  }

  @SideEffectsOnly("#1.next")
  static void reassignParenthesizedParameterThenWrite(Node p, Node q) {
    (p) = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  @SideEffectsOnly("#1")
  static void reassignOtherParameterThenWrite(Node p, Node q) {
    q = p;
    p.next.value++;
  }

  @SideEffectsOnly("#1.next")
  static void reassignParameterNewThenWriteField(Node p) {
    p = new Node();
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  @SideEffectsOnly("#1.next")
  static void writeOnly(Node p) {
    p.next.value++;
  }

  // An increment or compound assignment of an index parameter changes which element an expression
  // denotes.
  @SideEffectsOnly("#1[#2]")
  static void incrementIndexThenWrite(Node[] a, int i) {
    i++;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[i].value++;
  }

  @SideEffectsOnly("#1[#2]")
  static void decrementIndexThenWrite(Node[] a, int i) {
    --i;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[i].value++;
  }

  @SideEffectsOnly("#1[#2]")
  static void compoundAssignIndexThenWrite(Node[] a, int i) {
    i += 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[i].value++;
  }

  @SideEffectsOnly("#1[#2]")
  static void writeIndexed(Node[] a, int i) {
    a[i].value++;
  }

  // Incrementing a local variable does not affect the annotation.
  @SideEffectsOnly("#1[#2]")
  static void incrementLocalThenWrite(Node[] a, int i) {
    int j = 0;
    j++;
    a[i].value++;
  }
}
