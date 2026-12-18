// A callee that is permitted to modify an expression might also modify the objects that are reached
// through it.  So if the method being checked stores into such an object an object whose
// modification its `@SideEffectsOnly` annotation does not permit, the call is not permitted.

import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class StoreBelowCalleeTargetSeonly {

  static class Node {
    Node next;
    int value;
    String name;

    @SideEffectFree
    Node() {}

    @SideEffectFree
    Node(Node next) {
      this.next = next;
    }
  }

  static class Holder {
    Node[] saved;
    int count;

    @SideEffectFree
    Holder() {}
  }

  interface Save {
    @SideEffectsOnly("#1")
    void run(Holder h);
  }

  Node f;

  int count;

  @SideEffectsOnly("#1")
  static void touch(Node n) {
    n.next.value++;
  }

  @SideEffectsOnly("#1")
  static void touchArray(Node[] nodes) {
    nodes[0].value++;
  }

  @SideEffectsOnly("#1")
  static void modify(Node[][] rows) {
    rows[0][0].value++;
  }

  @SideEffectsOnly("this")
  void bump() {
    this.f.value++;
  }

  @SideEffectsOnly("#1")
  static void clear(int[] counts) {
    counts[0] = 0;
  }

  // No object is reached through an array of primitives.
  @SideEffectsOnly({"#1", "#2.next"})
  static void storeUnrelatedThenModifyPrimitiveArray(int[] counts, Node p, Node outside) {
    p.next = outside;
    clear(counts);
  }

  @SideEffectsOnly("#1")
  void storeBelowParameter(Node p, Node q) {
    p.next = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    touch(p);
  }

  @SideEffectsOnly("#1")
  void storeBelowAlias(Node p, Node q) {
    Node a = p;
    a.next = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    touch(a);
  }

  @SideEffectsOnly({"#1", "#2"})
  void storeBelowOtherParameter(Node p, Node q, Node r) {
    // `p` and `q` might be the same object.
    q.next = r;
    // :: error: (purity.incorrect.sideeffectsonly)
    touch(p);
  }

  @SideEffectsOnly("#1")
  void storeIntoInnerArray(Node[] items, Node outside) {
    Node[] inner = items;
    inner[0] = outside;
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(new Node[][] {inner});
  }

  @SideEffectsOnly("#1")
  void storeIntoInnerArrayLocal(Node[] items, Node outside) {
    Node[] inner = items;
    inner[0] = outside;
    Node[][] outer = {inner};
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(outer);
  }

  @SideEffectsOnly("this")
  void storeBelowThis(Node x) {
    this.f = x;
    // :: error: (purity.incorrect.sideeffectsonly)
    this.bump();
  }

  @SideEffectsOnly("#1")
  void storeNewObjectBelow(Node p, Node q) {
    // The new object's field might be an object that existed before the call, as it is here.
    p.next = new Node(q);
    // :: error: (purity.incorrect.sideeffectsonly)
    touch(p);
  }

  @SideEffectsOnly("#1")
  void storeFreshLocalBelow(Node p, Node q) {
    Node n = new Node();
    n.next = q;
    p.next = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    touch(p);
  }

  @SideEffectsOnly({"#1", "#2"})
  void storePermittedObjectBelow(Node p, Node q) {
    p.next = q;
    touch(p);
  }

  @SideEffectsOnly({"this", "#1"})
  void storePermittedObjectBelowThis(Node x) {
    this.f = x;
    this.bump();
  }

  @SideEffectsOnly("#1")
  void storeNullBelow(Node p) {
    p.next = null;
    touch(p);
  }

  @SideEffectsOnly("#1")
  void storeUnmodifiableBelow(Node p, String s) {
    p.value = 3;
    p.name = s;
    touch(p);
  }

  @SideEffectsOnly("#1")
  void storeIntoUnescapedFreshObject(Node p, Node q) {
    Node n = new Node();
    n.next = q;
    touch(p);
  }

  @SideEffectsOnly("#1")
  void lambdaStoresCapturedLocal(Node p) {
    Node[] a = new Node[1];
    Node[] b = a;
    Save save = x -> x.saved = a;
    save.run(new Holder());
    // :: error: (purity.incorrect.sideeffectsonly)
    touchArray(b);
  }

  @SideEffectsOnly("#1")
  void lambdaStoresCapturedLocalThroughBodyLocal(Node p) {
    Node[] a = new Node[1];
    Save save =
        x -> {
          Node[] t = a;
          x.saved = t;
        };
    save.run(new Holder());
    // :: error: (purity.incorrect.sideeffectsonly)
    touchArray(a);
  }

  @SideEffectsOnly("#1")
  void lambdaStoresIntoCapturedLocal(Node p, Node outside) {
    Node[] a = new Node[1];
    // The lambda body is checked against the annotation of `run`, which does not permit modifying
    // `a`.  The escape is also recorded, in case the lambda body is not checked.
    // :: error: (purity.incorrect.sideeffectsonly)
    Save save = x -> a[0] = outside;
    save.run(new Holder());
    // :: error: (purity.incorrect.sideeffectsonly)
    touchArray(a);
  }

  @SideEffectsOnly("#1")
  void lambdaStoresUnmodifiable(Node p) {
    Node[] a = new Node[1];
    Save save = x -> x.count = 1;
    save.run(new Holder());
    touchArray(a);
  }
}
