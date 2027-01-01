// A `@SideEffectsOnly` expression such as `#1.next` permits effects on the object that `p.next`
// denotes when the method is called.  If the method assigns to `p.next`, then a write through
// `p.next` might modify another object, which the annotation does not permit modifying.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class ReassignedFieldSeonly {

  static class Node {
    int value;
    Node next;
    Node[] children;
    static Node global;

    @SideEffectFree
    Node() {}

    @SideEffectFree
    Node(Node next) {
      this.next = next;
    }

    @Pure
    final Node self() {
      return this;
    }

    @Pure
    Node pick(Node other) {
      return other.next != null ? other.next : next;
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
    p.children = new Node[] {SHARED, null};
    p.children[1] = null;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.children[0].value++;
  }

  // Elements at different constant indexes are different slots, even of the same array.
  @SideEffectsOnly("#1")
  static void assignElementThenWriteThroughOtherElement(Node[] a, Node q) {
    a[0] = q;
    a[1].value++;
  }

  @SideEffectsOnly("#1")
  static void assignElementThenWriteThroughSameElement(Node[] a, Node q) {
    a[0] = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[0].value++;
  }

  @SideEffectsOnly("#1")
  static void assignElementThenWriteThroughUnknownElement(Node[] a, Node q, int i) {
    a[0] = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[i].value++;
  }

  @SideEffectsOnly("#1")
  static void assignVariableElementThenWriteThroughElement(Node[] nodes, int k) {
    nodes[k] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    nodes[0].value++;
  }

  // At a call `redirectVarargsElement(q, n)`, `#2[0]` is `n`, but the write would modify `q`.
  @SideEffectsOnly("#2[0]")
  static void redirectVarargsElement(Node q, Node... nodes) {
    nodes[0] = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    nodes[0].value++;
  }

  static class VarargsElementRedirector {
    @SideEffectsOnly("#2[0]")
    VarargsElementRedirector(Node q, Node... nodes) {
      nodes[0] = q;
      // :: error: (purity.incorrect.sideeffectsonly)
      nodes[0].value++;
    }
  }

  // The value of an operation on literals is known, just as that of a literal is.
  @SideEffectsOnly("#1")
  static void assignConstantOperationElementThenWriteThroughOtherElement(Node[] a, Node q) {
    a[1 + 1] = q;
    a[(3 - 1) * 2] = q;
    a[1 << 3] = q;
    // Shifting an `int` uses only the low-order 5 bits of the shift distance, so the index is 2.
    a[1 << 33] = q;
    a[3 & 1] = q;
    a[0].value++;
  }

  @SideEffectsOnly("#1")
  static void assignConstantOperationElementThenWriteThroughSameElement(Node[] a, Node q) {
    a[1 + 1] = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[2].value++;
  }

  @SideEffectsOnly("#1")
  static void assignBitwiseAndElementThenWriteThroughSameElement(Node[] a, Node q) {
    a[2 & 1] = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[0].value++;
  }

  // The addition overflows, so the index is 0.
  @SideEffectsOnly("#1")
  static void assignOverflowingIndexThenWriteThroughSameElement(Node[] a, Node q) {
    a[2147483647 + 2147483647 + 2] = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[0].value++;
  }

  // Stores to other elements of an array that a field holds do not change an element.
  @SideEffectsOnly({"#1", "#2"})
  static void assignOtherElementsThenWriteThroughFieldElement(Node p, Node[] other) {
    p.children[1] = SHARED;
    other[2] = SHARED;
    p.children[0].value++;
  }

  @SideEffectsOnly({"#1", "#2"})
  static void assignSameElementThenWriteThroughFieldElement(Node p, Node[] other) {
    p.children[1] = SHARED;
    other[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.children[0].value++;
  }

  @SideEffectsOnly("#1.next")
  static void reassignNewThenCall(Node p) {
    p.next = new Node();
    // The callee might modify an object that is reached through the new object, and a field of the
    // new object might be an object that existed before the call.
    // :: error: (purity.incorrect.sideeffectsonly)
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

  // Each result of the `switch` expression is a new object.
  @SideEffectsOnly("#1")
  static void reassignSwitchNewThenWrite(Node p, int kind) {
    p.next =
        switch (kind) {
          case 0 -> new Node();
          default -> {
            yield new Node();
          }
        };
    p.next.value++;
  }

  @SideEffectsOnly("#1")
  static void reassignSwitchExistingThenWrite(Node p, int kind) {
    p.next =
        switch (kind) {
          case 0 -> new Node();
          default -> {
            yield SHARED;
          }
        };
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

  // A copy of a local variable that always holds null also always holds null.
  @SideEffectsOnly("#1.next")
  static void reassignNullCopyThenWriteThroughField(Node p, boolean clear) {
    Node nil = null;
    Node copy = nil;
    if (clear) {
      p.next = copy;
    }
    if (p.next != null) {
      p.next.next.value++;
    }
  }

  @SideEffectsOnly("#1.next")
  static void reassignNullAssignmentThenWriteThroughField(Node p) {
    Node nil;
    p.next = (nil = null);
    if (p.next != null) {
      p.next.next.value++;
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

  @SideEffectsOnly("#1.next")
  static void setNext(Node p, Node n) {
    p.next = n;
  }

  // A callee that assigns to the listed expression changes what it denotes.
  @SideEffectsOnly("#1.next")
  static void callReassignThenWrite(Node p) {
    setNext(p, SHARED);
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  @SideEffectsOnly("#1.next")
  static void callReassignOnly(Node p) {
    setNext(p, SHARED);
  }

  // The check is flow-insensitive, so the order of the statements does not matter.
  @SideEffectsOnly("#1.next")
  static void writeThenCallReassign(Node p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    increment(p.next);
    setNext(p, SHARED);
  }

  // A callee that assigns to a receiver within the listed expression changes what it denotes.
  @SideEffectsOnly({"#1.next", "#1.next.next"})
  static void callReassignReceiverThenWrite(Node p) {
    setNext(p, SHARED);
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.next.value++;
  }

  // A callee whose annotation lists one of its formal parameters cannot assign to the caller's
  // expression.
  @SideEffectsOnly("#1.next")
  static void callIncrementThenWrite(Node p) {
    increment(p.next);
    p.next.value++;
  }

  // A callee that assigns to a field that is reached through a listed expression.
  @SideEffectsOnly("#1")
  static void callReassignReachedThenWrite(Node p) {
    setNext(p, SHARED);
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  @SideEffectsOnly("#1")
  static void resetNext(Node p) {
    p.next = SHARED;
  }

  // A callee that is permitted to side-effect `#1` may assign `p.next`, which is reached through
  // it, but the checker does not consider such an assignment.  Therefore, the checker does not
  // report the write, although it might modify `SHARED`, which need not be reached through `p` on
  // entry.
  @SideEffectsOnly("#1")
  static void callReassignUnlistedReachedThenWrite(Node p) {
    resetNext(p);
    p.next.value++;
  }

  // A call within a loop might assign what a previous execution of the same call modified through.
  // The annotation of `setNext` permits it both to assign `p.next` and to modify the object that
  // `p.next` denotes, so a second execution might modify the object that the first one assigned.
  @SideEffectsOnly("#1.next")
  static void callReassignInLoop(Node p, int n) {
    for (int i = 0; i < n; i++) {
      // :: error: (purity.incorrect.sideeffectsonly)
      setNext(p, SHARED);
    }
  }

  @SideEffectsOnly("#1.value")
  static void setValue(Node p, int v) {
    p.value = v;
  }

  // A value of primitive type is not an object, so two calls that each assign a listed location of
  // primitive type do not interfere.
  @SideEffectsOnly("#1.value")
  static void callAssignPrimitiveTwice(Node p) {
    setValue(p, 1);
    setValue(p, 2);
  }

  // No object is reached through a value of primitive type, so storing an unlisted object below
  // `p` does not affect a call that modifies only `p.value`.
  @SideEffectsOnly("#1")
  static void storeThenAssignPrimitive(Node p, Node q) {
    p.next = q;
    setValue(p, 1);
  }

  // A call that might modify any object that is reached through `p` might modify the object that
  // a previous call stored into `p.next`, which need not be reached through `p` on entry.
  @SideEffectsOnly("#1")
  static void callReassignThenModifyReached(Node p) {
    setNext(p, SHARED);
    // :: error: (purity.incorrect.sideeffectsonly)
    increment(p);
  }

  @SideEffectsOnly({"#1", "#2.next"})
  static void reassignAndClear(Node[] a, Node p) {
    p.next = SHARED;
    a[0] = null;
  }

  // The elements of an array that a call site creates are evaluated before the call, so the call's
  // own assignment to `p.next` does not change which object the array holds.
  @SideEffectsOnly("#1.next")
  static void callWithArrayOfListed(Node p) {
    reassignAndClear(new Node[] {p.next}, p);
  }

  // Likewise for a local copy of `p.next` that is made before the call.
  @SideEffectsOnly("#1.next")
  static void callWithArrayOfLocalCopy(Node p) {
    Node saved = p.next;
    reassignAndClear(new Node[] {saved}, p);
  }

  // Another call's assignment to `p.next` still counts.  Conversely, `setNext` might modify the
  // object that `p.next` denotes, which `reassignAndClear` might have assigned, as in
  // `callReassignInLoop`.
  @SideEffectsOnly("#1.next")
  static void callWithArrayOfLocalCopyAfterReassign(Node p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    setNext(p, SHARED);
    Node saved = p.next;
    // :: error: (purity.incorrect.sideeffectsonly)
    reassignAndClear(new Node[] {saved}, p);
  }

  // A value of primitive type is not an object, so a store into a listed location of primitive type
  // does not interfere with a call that assigns it.
  @SideEffectsOnly("#1.value")
  static void assignPrimitiveThenCallAssignPrimitive(Node p) {
    p.value = 2;
    setValue(p, 1);
  }

  static final class CellHolder {
    final Node cell = new Node();
    int count;

    @Pure
    Node getCell() {
      return cell;
    }
  }

  @SideEffectsOnly("#1.getCell()")
  static void bumpCell(CellHolder h) {
    h.getCell().value++;
  }

  @SideEffectsOnly("#1")
  static void bumpCount(CellHolder h) {
    h.count++;
  }

  // A callee can modify the object that a getter returns, but it cannot assign the getter call, so
  // `bumpCell` stores nothing below `h`.
  @SideEffectsOnly("#1")
  static void bumpCellThenCount(CellHolder h) {
    bumpCell(h);
    bumpCount(h);
  }

  static class FixedHolder {
    FixedHolder next;
    final Node fixed = new Node();

    @SideEffectFree
    FixedHolder() {}
  }

  @SideEffectsOnly("#1.next.fixed")
  static void bumpFixed(FixedHolder h) {
    h.next.fixed.value++;
  }

  // A callee cannot assign a final field, even if a receiver within it is not final, so the call
  // does not change what `h.next.fixed` denotes.
  @SideEffectsOnly("#1.next.fixed")
  static void callModifyFinalFieldThenWrite(FixedHolder h) {
    bumpFixed(h);
    h.next.fixed.value++;
  }

  @SideEffectsOnly("#1.children")
  static void reassignArrayThenWrite(Node p) {
    p.children = SHARED.children;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.children[0] = null;
  }

  // Two formal parameters might be the same object, so assigning to a field of one might change
  // what a listed expression that is reached through the other denotes.
  @SideEffectsOnly({"#1.next", "#2"})
  static void reassignThroughOtherParameterThenWrite(Node p, Node q) {
    q.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  // Assigning to a field of an object that the method created does not change what a listed
  // expression denotes.
  @SideEffectsOnly("#1.next")
  static void assignFieldOfFreshThenWrite(Node p) {
    Node fresh = new Node();
    fresh.next = SHARED;
    p.next.value++;
  }

  // An assignment to one element of an array might change what an access with a different index
  // denotes, because the indexes might be equal.
  @SideEffectsOnly("#1.children")
  static void reassignElementThenWriteThroughOtherElement(Node p, int k) {
    p.children[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.children[k].value++;
  }

  // A write through a local variable that aliases a listed expression is covered only if the same
  // write through the listed expression would be.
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

  // The alias holds either the object that `p.next` denoted on entry or a new object.  A callee
  // might modify an object that is reached through the new object.
  @SideEffectsOnly("#1.next")
  static void reassignNewThenWriteThroughAlias(Node p) {
    p.next = new Node();
    Node alias = p.next;
    alias.value++;
    // :: error: (purity.incorrect.sideeffectsonly)
    increment(alias);
  }

  // Each alternative is either permitted or a new object, so a write to the alias's own field is
  // permitted.  But a field of the new object might be an object that existed before the call.
  @SideEffectsOnly("#1")
  static void aliasOfParameterOrNew(Node p, boolean flag) {
    Node a = flag ? p : new Node();
    a.value++;
    // :: error: (purity.incorrect.sideeffectsonly)
    a.next.value++;
    // :: error: (purity.incorrect.sideeffectsonly)
    increment(a);
  }

  @SideEffectsOnly("#1")
  static void aliasOfParameterOrNull(Node p, boolean flag) {
    Node a = flag ? p : null;
    if (a != null) {
      a.value++;
      a.next.value++;
    }
  }

  @SideEffectsOnly("#1")
  static void aliasOfUnpermittedOrNew(Node p, boolean flag) {
    Node a = flag ? SHARED : new Node();
    // :: error: (purity.incorrect.sideeffectsonly)
    a.value++;
  }

  // A listed assignment target can be written through a local variable that always holds the
  // listed expression's receiver.
  @SideEffectsOnly("#1.next")
  static void assignListedThroughAlias(Node p, Node q) {
    Node a = p;
    a.next = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    a.value = 1;
  }

  // A field of a local variable that always holds the listed expression's receiver is the listed
  // expression.
  @SideEffectsOnly("#1.next")
  static void writeThroughListedFieldOfAlias(Node p) {
    Node alias = p;
    alias.next.value = 1;
  }

  @SideEffectsOnly("#1.next")
  static void reassignThenWriteThroughListedFieldOfAlias(Node p) {
    Node alias = p;
    p.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.next.value = 1;
  }

  @SideEffectsOnly("#1.next")
  static void writeThroughUnlistedFieldOfAlias(Node p) {
    Node alias = p;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.children[0].value = 1;
  }

  @SideEffectsOnly("#1.next")
  static void assignListedThroughSharedAlternatives(Node p, Node q, boolean flag) {
    Node a = p;
    Node b = flag ? a : a;
    b.next = q;
  }

  @SideEffectsOnly("#1.next")
  static void assignListedThroughSelfCopiedAlias(Node p, Node q, boolean flag) {
    Node a = p;
    if (flag) {
      a = a;
    }
    a.next = q;
  }

  @SideEffectsOnly("#1.next")
  static void assignListedThroughSelfCopiedPossibleAlias(Node p, Node q, boolean flag) {
    Node a = flag ? p : q;
    if (flag) {
      a = a;
    }
    // :: error: (purity.incorrect.sideeffectsonly)
    a.next = q;
  }

  // A listed target can be reached through a field of an alias.
  @SideEffectsOnly("#1.next.value")
  static void assignListedThroughFieldOfAlias(Node p) {
    Node a = p;
    a.next.value = 1;
  }

  @SideEffectsOnly("#1.next.value")
  static void assignUnlistedThroughFieldOfAlias(Node p) {
    Node a = p;
    // :: error: (purity.incorrect.sideeffectsonly)
    a.next.next = null;
  }

  // A field of a new object might be an object that existed before the call.
  @SideEffectsOnly("#1.next.value")
  static void assignListedThroughFieldOfPossiblyNewAlias(Node p, boolean flag) {
    Node a = flag ? p : new Node();
    // :: error: (purity.incorrect.sideeffectsonly)
    a.next.value = 1;
  }

  // A field of an alias denotes what the same field of the aliased expression denotes.
  @SideEffectsOnly("#1.next")
  static void copyFieldOfAliasThenWrite(Node p) {
    Node a = p;
    Node b = a.next;
    b.value++;
  }

  @SideEffectsOnly("#1.next")
  static void reassignThenCopyFieldOfAliasThenWrite(Node p) {
    p.next = SHARED;
    Node a = p;
    Node b = a.next;
    // :: error: (purity.incorrect.sideeffectsonly)
    b.value++;
  }

  @SideEffectsOnly("#1.next")
  static void passFieldOfAlias(Node p) {
    Node a = p;
    increment(a.next);
  }

  @SideEffectsOnly("#1.next")
  static void reassignThenPassFieldOfAlias(Node p) {
    Node a = p;
    a.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    increment(a.next);
  }

  // Each alternative is checked, even if another alternative checked the same alias.
  @SideEffectsOnly("#1.next")
  static void writeThroughListedOfSharedAlternatives(Node p, boolean flag) {
    Node a = p;
    Node b = flag ? a : a;
    b.next.value = 1;
  }

  @SideEffectsOnly("#1.next")
  static void writeThroughListedOfSelfCopiedAlias(Node p, boolean flag) {
    Node a = p;
    if (flag) {
      a = a;
    }
    a.next.value = 1;
  }

  @SideEffectsOnly("#1.next")
  static void assignListedThroughPossibleAlias(Node p, Node q, boolean flag) {
    Node a = flag ? p : q;
    // :: error: (purity.incorrect.sideeffectsonly)
    a.next = q;
  }

  // A store through a cast into an object that the method created does not change what a listed
  // expression denotes.
  @SideEffectsOnly("#1.next")
  static void assignFieldOfCastFreshThenWrite(Node p, Node q) {
    Object scratch = new Node();
    ((Node) scratch).next = q;
    p.next.value++;
  }

  @SideEffectsOnly("#1")
  static void writeThroughFieldOfAlias(Node p) {
    Node alias = p;
    alias.next.value++;
  }

  @SideEffectsOnly("#1")
  static void reassignThenWriteThroughFieldOfAlias(Node p) {
    Node alias = p;
    p.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.next.value++;
  }

  // Assigning to a field through an alias changes what the listed expression reaches.
  @SideEffectsOnly("#1")
  static void reassignThroughAliasThenWrite(Node p) {
    Node alias = p;
    alias.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  // Two formal parameters might be the same object, so assigning to a field of one might change
  // what a listed expression that is reached through the other denotes.
  @SideEffectsOnly({"#1.next", "#2"})
  static void reassignThroughOtherParameterThenWriteThroughAlias(Node p, Node q) {
    q.next = SHARED;
    Node alias = p.next;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.value++;
  }

  // The annotation permits modifying the object that `p.next` denotes after the assignment.
  @SideEffectsOnly({"#1", "#2"})
  static void assignPermittedParameterThenWrite(Node p, Node q) {
    p.next = q;
    p.next.value++;
    p.next.next.value++;
    increment(p.next);
  }

  @SideEffectsOnly({"#1.next", "#2"})
  static void assignPermittedParameterToListedThenWrite(Node p, Node q, boolean flag) {
    p.next = flag ? q : null;
    p.next.value++;
  }

  // The annotation permits modifying `q.next`, but not `q`.
  @SideEffectsOnly({"#1.next", "#2.next"})
  static void assignPartlyPermittedParameterThenWrite(Node p, Node q) {
    p.next = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  @SideEffectsOnly({"#1", "#2"})
  static void assignPermittedParameterOrSharedThenWrite(Node p, Node q, boolean flag) {
    p.next = flag ? q : SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  // `p.next.next` is `SHARED`.
  @SideEffectsOnly({"#1", "#2"})
  static void assignPermittedParameterAndItsFieldThenWrite(Node p, Node q) {
    p.next = q;
    q.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.next.value++;
  }

  // The store might lead `pick()` to return an object other than the parameter.
  @SideEffectsOnly({"#1", "#2"})
  static void assignPermittedParameterThenWriteThroughCall(Node p, Node q) {
    p.next = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.pick(p).value++;
  }

  // Assigning to a field of an object that the method created does not change what a listed
  // expression denotes.
  @SideEffectsOnly("#1.next")
  static void assignFieldOfFreshThenWriteThroughAlias(Node p) {
    Node fresh = new Node();
    fresh.next = SHARED;
    Node alias = p.next;
    alias.value++;
  }

  @SideEffectsOnly("#1")
  static void traversal(Node p) {
    Node cur = p;
    while (cur != null) {
      cur.value++;
      cur = cur.next;
    }
  }

  @SideEffectsOnly("#1")
  static void reassignThenTraversal(Node p) {
    p.next = SHARED;
    Node cur = p;
    while (cur != null) {
      // :: error: (purity.incorrect.sideeffectsonly)
      cur.value++;
      cur = cur.next;
    }
  }

  // A callee that assigns to the listed expression changes what an alias of it might hold.
  @SideEffectsOnly("#1.next")
  static void callReassignThenWriteThroughAlias(Node p) {
    setNext(p, SHARED);
    Node alias = p.next;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.value++;
  }

  // A callee that assigns to a field through an alias changes what the listed expression reaches.
  @SideEffectsOnly("#1")
  static void callReassignThroughAliasThenWrite(Node p) {
    Node alias = p;
    setNext(alias, SHARED);
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  // `this` cannot be reassigned, so assigning to one of its fields does not change what it denotes.
  int count;

  @SideEffectsOnly("this")
  void assignField() {
    count = SHARED.value;
    count++;
  }

  // Assigning to a field that is reached through a listed expression is permitted, but a write
  // through that field might then modify another object.
  Node node;

  @SideEffectsOnly("this")
  void storeThenWrite(Node n) {
    node = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    node.value++;
  }

  @SideEffectsOnly("this")
  void storeThenCall(Node n) {
    this.node = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    increment(this.node);
  }

  @SideEffectsOnly("this")
  void storeOnly(Node n) {
    node = n;
  }

  @SideEffectsOnly("this")
  void storeThenAssignField(Node n) {
    node = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    node.next = null;
  }

  @SideEffectsOnly("this")
  void writeOnly() {
    node.value++;
    node.next.value++;
    increment(node.next);
  }

  @SideEffectsOnly("#1")
  static void storeThenWriteThroughParameter(Node p) {
    p.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  @SideEffectsOnly("#1")
  static void storeNewThenWriteThroughParameter(Node p) {
    p.next = new Node(SHARED);
    p.next.value++;
    // The callee might modify `p.next.next`, which is `SHARED`.
    // :: error: (purity.incorrect.sideeffectsonly)
    increment(p.next);
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.next.value++;
  }

  static class Holder {
    Node node;

    // A constructor may modify the object under construction, but not an object that it stores
    // into a field of that object.
    @SideEffectsOnly("this")
    Holder(Node n) {
      this.node = n;
      // :: error: (purity.incorrect.sideeffectsonly)
      this.node.value++;
    }

    @SideEffectsOnly("this")
    Holder() {
      this.node = new Node();
      this.node.value++;
    }
  }

  // A field initializer assigns to the field, just as an assignment in the constructor does.
  static class InitializedHolder {
    Node shared = SHARED;
    final Node finalShared = SHARED;
    Node fresh = new Node();

    @SideEffectsOnly("this")
    InitializedHolder() {
      // :: error: (purity.incorrect.sideeffectsonly)
      shared.value++;
      // :: error: (purity.incorrect.sideeffectsonly)
      finalShared.value++;
      fresh.value++;
    }
  }

  // A static field is not part of the object that it is accessed through.
  @SideEffectsOnly("#1.next")
  static void reassignNewThenWriteStaticField(Node p) {
    p.next = new Node();
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.global = null;
  }

  // A listed assignment target is not permitted if its receiver might denote another object.
  @SideEffectsOnly({"#1.next", "#1.next.value"})
  static void reassignThenAssignListed(Node p) {
    p.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value = 3;
  }

  @SideEffectsOnly({"#1.next", "#1.next.value"})
  static void reassignNewThenAssignListed(Node p) {
    p.next = new Node();
    p.next.value = 3;
  }

  @SideEffectsOnly({"#1.next", "#1.next.value"})
  static void assignListed(Node p) {
    p.next.value = 3;
  }

  // A static field denotes the same location however it is written.
  @SideEffectsOnly({"#1", "Node.global"})
  static void reassignStaticFieldThenWriteThroughInstance(Node p) {
    Node.global = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.global.value++;
  }

  // A local variable that always holds null assigns no object.
  @SideEffectsOnly("#1")
  static void writeThenReassignNullLocal(Node p) {
    Node empty = null;
    p.next.next.value++;
    p.next = empty;
  }

  // A copy of a local variable that always holds null also always holds null.
  @SideEffectsOnly("#1")
  static void writeThenReassignCopiedNullLocal(Node p) {
    Node empty = null;
    Node copy = empty;
    p.next.next.value++;
    p.next = copy;
  }

  // A `switch` expression each of whose results is null assigns no object.
  @SideEffectsOnly("#1")
  static void writeThenReassignNullSwitch(Node p, int k) {
    p.next.next.value++;
    p.next =
        switch (k) {
          case 0 -> (Node) null;
          default -> null;
        };
  }

  // A branch that is a copy of a local variable that always holds null assigns no object.
  @SideEffectsOnly("#1.next")
  static void reassignConditionalNewOrCopiedNullLocalThenWrite(Node p, boolean b) {
    Node empty = null;
    Node copy = empty;
    p.next = b ? new Node() : copy;
    if (b) {
      p.next.value = 1;
    }
  }

  // The same holds if the conditional expression is first assigned to a local variable.
  @SideEffectsOnly("#1.next")
  static void reassignLocalNewOrNullLocalThenWrite(Node p, boolean b) {
    Node empty = null;
    Node local = b ? new Node() : empty;
    p.next = local;
    if (b) {
      p.next.value = 1;
    }
  }

  @SideEffectsOnly("#1.next")
  static void reassignLocalNewOrExistingLocalThenWrite(Node p, boolean b) {
    Node existing = SHARED;
    Node local = b ? new Node() : existing;
    p.next = local;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value = 1;
  }

  // A copy of a local variable that always holds a new object does too.
  @SideEffectsOnly("#1.next")
  static void reassignCopiedFreshLocalThenWrite(Node p) {
    Node fresh = new Node();
    Node copy = fresh;
    p.next = copy;
    p.next.value++;
  }

  // The copy might hold an object that existed before the call.
  @SideEffectsOnly("#1.next")
  static void reassignCopiedMaybeExistingLocalThenWrite(Node p, Node q, boolean b) {
    Node maybeFresh = b ? new Node() : q;
    Node copy = maybeFresh;
    p.next = copy;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  // A local variable that always holds a new object is as fresh as a `new` expression.
  @SideEffectsOnly("#1.next")
  static void reassignFreshLocalThenWrite(Node p) {
    Node fresh = new Node();
    p.next = fresh;
    p.next.value++;
  }

  @SideEffectsOnly("#1.next")
  static void reassignFreshLocalThenWriteThroughField(Node p) {
    Node fresh = new Node(SHARED);
    p.next = fresh;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.next.value++;
  }

  // The value of an assignment expression is the value of its right-hand side.
  @SideEffectsOnly("#1.next")
  static void reassignNewAssignmentThenWrite(Node p) {
    Node fresh;
    p.next = (fresh = new Node());
    p.next.value++;
  }

  @SideEffectsOnly("#1.next")
  static void reassignExistingAssignmentThenWrite(Node p) {
    Node existing;
    p.next = (existing = SHARED);
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  // A conditional expression whose branches are all null assigns no object.
  @SideEffectsOnly("#1")
  static void writeThenReassignNullConditional(Node p, boolean b) {
    p.next.next.value++;
    p.next = b ? null : null;
  }

  static class Linked {
    Node node;

    @SideEffectFree
    Linked() {}

    // A class declared within the method has its own `this`.
    @SideEffectsOnly("this")
    void nestedAssignsOwnField() {
      class Sub extends Linked {
        void reset(Node x) {
          this.node = x;
          node = x;
        }
      }
      class Local {
        Node node;

        void reset(Node x) {
          node = x;
        }
      }
      this.node.value++;
    }

    // The method calls nothing, so it does not run the body of the nested class.
    @SideEffectsOnly("this")
    void nestedAssignsEnclosingField() {
      class Sub extends Linked {
        void reset(Node x) {
          Linked.this.node = x;
        }
      }
      this.node.value++;
    }

    @SideEffectsOnly("this")
    void localAssignsEnclosingField() {
      class Setter {
        void set(Node x) {
          node = x;
        }
      }
      this.node.value++;
    }

    @SideEffectsOnly("this")
    void nestedAssignsEnclosingFieldThenRuns(Node q) {
      class Setter {
        @SideEffectFree
        Setter() {}

        void set(Node x) {
          Linked.this.node = x;
        }
      }
      // :: error: (purity.unknown.sideeffectsonly)
      new Setter().set(q);
      // :: error: (purity.incorrect.sideeffectsonly)
      this.node.value++;
    }

    interface Resetter {
      void reset(Node x);
    }

    // The body of a lambda that the method returns does not run during the method.
    @SideEffectsOnly("this")
    Resetter returnsCallback() {
      this.node.value++;
      return x -> this.node = x;
    }

    // A side-effect-free method does not run the body of the lambda.
    @SideEffectsOnly("this")
    Resetter returnsCallbackAfterPureCall(Node q) {
      Resetter r = x -> this.node = x;
      identity(q);
      this.node.value++;
      return r;
    }

    @SideEffectsOnly("this")
    void runsCallback(Node q) {
      Resetter r = x -> this.node = x;
      // :: error: (purity.unknown.sideeffectsonly)
      r.reset(q);
      // :: error: (purity.incorrect.sideeffectsonly)
      this.node.value++;
    }

    // A qualified `super` denotes the same object as the qualified `this`.
    @SideEffectsOnly("this")
    void nestedAssignsOwnFieldThroughQualifiedSuper() {
      class Sub extends Linked {
        void reset(Node x) {
          Sub.super.node = x;
        }
      }
      this.node.value++;
    }

    // A reference cast does not change which object `this` denotes.
    @SideEffectsOnly("this")
    void nestedAssignsOwnFieldThroughCast() {
      class Sub extends Linked {
        void reset(Node x) {
          ((Linked) this).node = x;
        }
      }
      this.node.value++;
    }

    // A field of the nested object might hold an object that existed before the call, so a store
    // through it might change what `this.node` denotes.
    @SideEffectsOnly("this")
    void nestedAssignsThroughCapturedField(Node q) {
      Linked outer = this;
      class Local {
        final Linked owner = outer;

        @SideEffectFree
        Local() {}

        void reset(Node x) {
          this.owner.node = x;
        }
      }
      // :: error: (purity.unknown.sideeffectsonly)
      new Local().reset(q);
      // :: error: (purity.incorrect.sideeffectsonly)
      this.node.value++;
    }
  }

  static class Indexed {
    int index;
    Node[] children;
  }

  // Assigning to an index within a listed expression changes which element it denotes.
  @SideEffectsOnly({"#1.index", "#1.children[#1.index]"})
  static void reassignIndexThenWrite(Indexed p) {
    p.index = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.children[p.index].value++;
  }

  @SideEffectsOnly({"#1.index", "#1.children[#1.index]"})
  static void reassignIndexThenAssignElement(Indexed p) {
    p.index = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.children[p.index] = null;
  }

  @SideEffectsOnly("#1.children[#1.index]")
  static void writeThroughIndexedElement(Indexed p) {
    p.children[p.index].value++;
  }

  @SideEffectsOnly("#1.children[#1.index]")
  static void assignIndexedElement(Indexed p) {
    p.children[p.index] = null;
  }

  // The alias is replaced in the index as well as in the array.
  @SideEffectsOnly("#1.children[#1.index]")
  static void assignIndexedElementThroughAlias(Indexed p) {
    Indexed a = p;
    a.children[a.index] = null;
  }

  // The alias in the index differs from the alias in the array.
  @SideEffectsOnly("#1.children[#1.index]")
  static void assignElementThroughSeparateIndexAlias(Indexed p) {
    Indexed a = p;
    Indexed b = a;
    a.children[b.index] = null;
    p.children[b.index].value++;
  }

  @SideEffectsOnly("#1.children[#1.index]")
  static void assignElementThroughMixedIndexAlias(Indexed p, Indexed q, boolean flag) {
    Indexed a = p;
    Indexed b = flag ? p : q;
    // :: error: (purity.incorrect.sideeffectsonly)
    a.children[b.index] = null;
  }

  @SideEffectsOnly({"#1.index", "#1.children[#1.index]"})
  static void reassignIndexThenAssignElementThroughSeparateIndexAlias(Indexed p) {
    Indexed a = p;
    Indexed b = a;
    p.index = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    a.children[b.index] = null;
  }

  @SideEffectsOnly({"#1.index", "#1.children[#1.index]"})
  static void reassignIndexThenAssignElementThroughAlias(Indexed p) {
    Indexed a = p;
    p.index = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    a.children[a.index] = null;
  }

  // A copy of a listed index has its value, unless the copy is changed.
  @SideEffectsOnly("#1[#2]")
  static void assignElementThroughCopiedIndex(Node[] a, int i) {
    int j = i;
    a[j] = null;
  }

  @SideEffectsOnly("#1[#2]")
  static void assignElementThroughIncrementedIndex(Node[] a, int i) {
    int j = i;
    j++;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[j] = null;
  }

  @SideEffectsOnly("#1[#2]")
  static void assignElementThroughCopyOfDecrementedIndex(Node[] a, int i) {
    int j = i;
    --j;
    int k = j;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[k] = null;
  }

  static class Flags {
    boolean flag;
  }

  @Pure
  static int slot(boolean b) {
    return b ? 1 : 0;
  }

  // `b` might be null even if `p` is not.  That is irrelevant to `b.flag` but not to `b == null`.
  @SideEffectsOnly("#1[slot((#3 || #2.flag) && (#2 == null))]")
  static void assignElementThroughNullableIndexAlias(
      Node[] cells, Flags p, boolean skip, boolean choose) {
    Flags a = choose ? p : null;
    Flags b = a;
    // :: error: (purity.incorrect.sideeffectsonly)
    cells[slot((skip || b.flag) && (b == null))] = null;
  }

  // An increment or a compound assignment changes the value of an index, too.
  @SideEffectsOnly({"#1.index", "#1.children[#1.index]"})
  static void incrementIndexThenWrite(Indexed p) {
    p.index++;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.children[p.index].value++;
  }

  @SideEffectsOnly({"#1.index", "#1.children[#1.index]"})
  static void compoundAssignIndexThenAssignElement(Indexed p) {
    p.index += 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.children[p.index] = null;
  }

  @SideEffectsOnly("#1.index")
  static void incrementIndex(Indexed p) {
    p.index++;
  }

  // A callee that assigns to an index changes which element a listed expression denotes, too.
  @SideEffectsOnly({"#1.index", "#1.children[#1.index]"})
  static void callIncrementIndexThenWrite(Indexed p) {
    incrementIndex(p);
    // :: error: (purity.incorrect.sideeffectsonly)
    p.children[p.index].value++;
  }

  @SideEffectsOnly({"#1.index", "#1.children[#1.index]"})
  static void callIncrementIndexThenAssignElement(Indexed p) {
    incrementIndex(p);
    // :: error: (purity.incorrect.sideeffectsonly)
    p.children[p.index] = null;
  }

  // A callee that assigns to another field does not.
  @SideEffectsOnly({"#2.value", "#1.children[#1.index]"})
  static void callUnrelatedThenAssignElement(Indexed p, Node q) {
    setValue(q);
    p.children[p.index] = null;
  }

  // The primitive value of a listed field cannot be redirected, so a callee may also assign to it.
  @SideEffectsOnly("#1.index")
  static void assignIndexThenCallIncrementIndex(Indexed p) {
    p.index = 1;
    incrementIndex(p);
  }

  static class Slotted {
    Node marker;
    Node[] items;

    @Pure
    int slot() {
      return marker == null ? 1 : 0;
    }
  }

  // Assigning `null` can change the value of an index, too.
  @SideEffectsOnly({"#1.marker", "#1.items[#1.slot()]"})
  static void assignNullThenWriteThroughSelected(Slotted s) {
    s.marker = null;
    // :: error: (purity.incorrect.sideeffectsonly)
    increment(s.items[s.slot()]);
  }

  static class SelfSlotted {
    Node[] items;

    @Pure
    int slot() {
      return items[0] == null ? 1 : 0;
    }
  }

  // A store is performed after the index of its target is evaluated, so the store does not change
  // which element its own target denotes.
  @SideEffectsOnly("#1.items[#1.slot()]")
  static void assignSelectedElement(SelfSlotted s) {
    s.items[s.slot()] = null;
  }

  // But a store in a loop might change the index that the next iteration evaluates.
  @SideEffectsOnly("#1.items[#1.slot()]")
  static void assignSelectedElementInLoop(SelfSlotted s, int n) {
    for (int i = 0; i < n; i++) {
      // :: error: (purity.incorrect.sideeffectsonly)
      s.items[s.slot()] = null;
    }
  }

  static class FixedSlotted {
    Node marker;
    Node[] items;

    @Pure
    final int fixedSlot() {
      return 0;
    }
  }

  // A store does not change what a method returns if the method always returns the same literal.
  @SideEffectsOnly({"#1.marker", "#1.items[#1.fixedSlot()]"})
  static void assignNullThenAssignFixedSlot(FixedSlotted s) {
    s.marker = null;
    s.items[s.fixedSlot()] = null;
  }

  // An array of `String` cannot be an array of `Node`.
  @SideEffectsOnly({"#1", "#2"})
  static void assignStringElementThenWriteThroughNodeElement(Node[] nodes, String[] labels) {
    labels[0] = "x";
    nodes[0].value++;
  }

  @SideEffectsOnly({"#1", "#2"})
  static void assignObjectElementThenWriteThroughNodeElement(Node[] nodes, Object[] objects) {
    objects[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    nodes[0].value++;
  }

  static class Base {
    Node next;

    @SideEffectFree
    Base() {}
  }

  static final class Left extends Base {
    // The receiver of an unqualified inherited field is a `Left`, which cannot be a `Right`.
    @SideEffectsOnly({"this", "#1"})
    void assignInheritedThenWriteThroughRight(Right right) {
      next = SHARED;
      right.next.value++;
    }

    @SideEffectsOnly({"this", "#1"})
    void assignThisInheritedThenWriteThroughRight(Right right) {
      this.next = SHARED;
      right.next.value++;
    }

    // Likewise for a write through an alias of `right.next`.
    @SideEffectsOnly({"this.next", "#1.next"})
    void assignInheritedThenWriteThroughAliasOfRight(Right right, Node replacement) {
      next = replacement;
      Node a = right.next;
      a.value++;
    }

    @SideEffectsOnly({"this", "#1"})
    void assignInheritedThenWriteThroughBase(Base other) {
      next = SHARED;
      // :: error: (purity.incorrect.sideeffectsonly)
      other.next.value++;
    }
  }

  static final class Right extends Base {}

  // A `Left` cannot be a `Right`, so assigning to `left.next` does not change what `right.next`
  // denotes.
  @SideEffectsOnly({"#1", "#2"})
  static void assignLeftThenWriteThroughRight(Left left, Right right) {
    left.next = SHARED;
    right.next.value++;
  }

  @SideEffectsOnly({"#1", "#2"})
  static void assignBaseThenWriteThroughBase(Base b1, Base b2) {
    b1.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    b2.next.value++;
  }

  // `s.fixedSlot()` is always 0, so a store to `s.items[1]` does not change the element.
  @SideEffectsOnly("#1")
  static void assignOtherSlotThenWriteThroughFixedSlot(FixedSlotted s, Node q) {
    s.items[1] = q;
    s.items[s.fixedSlot()].value++;
  }

  @SideEffectsOnly("#1")
  static void assignSameSlotThenWriteThroughFixedSlot(FixedSlotted s, Node q) {
    s.items[0] = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    s.items[s.fixedSlot()].value++;
  }

  static class Gettable {
    Node next;

    @Pure
    Node getNext() {
      return next;
    }
  }

  @Pure
  static Node identity(Node n) {
    return n;
  }

  // A pure method's result depends on the state that it reads, which a store might change.
  @SideEffectsOnly({"#1.next", "#1.getNext()"})
  static void reassignThenWriteThroughGetter(Gettable p) {
    p.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.getNext().value++;
  }

  @SideEffectsOnly("#1.getNext()")
  static void writeThroughGetter(Gettable p) {
    p.getNext().value++;
  }

  // A store is performed after its receiver is evaluated, so the store does not change what its own
  // receiver denotes.
  @SideEffectsOnly("#1.getNext()")
  static void assignThroughGetter(Gettable p) {
    p.getNext().value = 1;
  }

  static class SelfPicker {
    SelfPicker next;

    @Pure
    SelfPicker pick() {
      return next == null ? SHARED_PICKER : this;
    }
  }

  static final SelfPicker SHARED_PICKER = new SelfPicker();

  @SideEffectsOnly("#1.pick()")
  static void assignThroughPick(SelfPicker p) {
    p.pick().next = null;
  }

  // The first store might clear `p.next`, so that the second store clears `SHARED_PICKER.next`.
  // The check is flow-insensitive, so each store is reported.
  @SideEffectsOnly("#1.pick()")
  static void assignThroughPickTwice(SelfPicker p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    p.pick().next = null;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.pick().next = null;
  }

  // Likewise, a previous iteration might change what `p.pick()` returns.
  @SideEffectsOnly("#1.pick()")
  static void assignThroughPickInLoop(SelfPicker p, int n) {
    for (int i = 0; i < n; i++) {
      // :: error: (purity.incorrect.sideeffectsonly)
      p.pick().next = null;
    }
  }

  // The expression that an enhanced `for` loop iterates over is evaluated once.
  @SideEffectsOnly("#1.pick()")
  static void assignThroughPickInIterable(SelfPicker p) {
    for (Object unused : new Object[] {p.pick().next = null}) {}
  }

  // The initializer of a classic `for` loop is evaluated once.
  @SideEffectsOnly("#1.pick()")
  static void assignThroughPickInForInitializer(SelfPicker p) {
    for (Object unused = (p.pick().next = null); unused != null; ) {}
  }

  @SideEffectsOnly("#1.pick()")
  static void assignThroughPickInForUpdate(SelfPicker p, int n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (int i = 0; i < n; i++, p.pick().next = null) {}
  }

  @SideEffectsOnly("#1.pick()")
  static void assignThroughPickInEnhancedForBody(SelfPicker p, Object[] array) {
    for (Object unused : array) {
      // :: error: (purity.incorrect.sideeffectsonly)
      p.pick().next = null;
    }
  }

  // A method that returns `this` denotes its receiver, including a new object.
  @SideEffectsOnly("#1.next")
  static void reassignNewThenWriteThroughSelf(Node p) {
    p.next = new Node();
    p.next.self().value = 1;
  }

  @SideEffectsOnly("#1.next")
  static void reassignThenWriteThroughSelf(Node p) {
    p.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.self().value = 1;
  }

  // A method that is passed an object that the method being checked created might read a field
  // that was assigned an object that existed before the call.
  @SideEffectsOnly("#1")
  static void assignFieldOfFreshThenWriteThroughCall(Node p) {
    Node scratch = new Node();
    scratch.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.pick(scratch).value++;
  }

  // A cast does not change which object its operand denotes.
  @SideEffectsOnly("#1")
  static void assignFieldOfFreshThenWriteThroughCallOnCast(Node p) {
    Node scratch = new Node();
    scratch.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.pick((Node) scratch).value++;
  }

  // A local variable that is not fresh might hold an object that the method created.
  @SideEffectsOnly("#1")
  static void assignFieldOfFreshThenWriteThroughCallOnAlias(Node p) {
    Node scratch = new Node();
    Node alias = scratch;
    scratch.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.pick(alias).value++;
  }

  // A formal parameter that is not reassigned holds an object that existed before the call.
  @SideEffectsOnly("#1.pick(#2)")
  static void assignFieldOfFreshThenWriteThroughCallOnParameter(Node p, Node q) {
    Node scratch = new Node();
    scratch.next = SHARED;
    p.pick(q).value++;
  }

  static class IndexPicker {
    Node first;
    Node second;

    @Pure
    Node pick(int i) {
      return i == 0 ? first : second;
    }
  }

  // A primitive argument is not a reference to an object that the method created.
  @SideEffectsOnly("#1")
  static void assignFieldOfFreshThenWriteThroughCallWithPrimitive(IndexPicker p) {
    Node scratch = new Node();
    scratch.next = SHARED;
    int i = 0;
    p.pick(i).value++;
  }

  @SideEffectsOnly("#1")
  static void assignFieldOfFreshThenPassConditional(IndexPicker p, boolean flag) {
    Node scratch = new Node();
    scratch.next = SHARED;
    p.pick(flag ? 0 : 1).value++;
  }

  // But a primitive argument might be read from an object that the method created, so a store to
  // that object might change which object the call returns.
  @SideEffectsOnly("#1")
  static void assignFieldOfFreshThenPassField(IndexPicker p) {
    Node scratch = new Node();
    scratch.value = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.pick(scratch.value).value++;
  }

  @SideEffectsOnly("#1")
  static void assignFieldOfFreshThenPassConditionalField(IndexPicker p, boolean flag) {
    Node scratch = new Node();
    scratch.value = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.pick(flag ? scratch.value : 1).value++;
  }

  @SideEffectsOnly("#1")
  static void assignFieldOfFreshThenPassCopyOfField(IndexPicker p) {
    Node scratch = new Node();
    scratch.value = 1;
    int i = scratch.value;
    int j = i + 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.pick(j).value++;
  }

  // A slot that holds a `Node` is never a slot that holds an `int`, so assigning to `a[...]` does
  // not change the index `positions[0]`, even for the next iteration.
  @SideEffectsOnly("#1[#2[0]]")
  static void assignElementIndexedByPrimitiveElement(Node[] a, int[] positions, int n) {
    for (int i = 0; i < n; i++) {
      a[positions[0]] = null;
    }
  }

  // A slot that holds a `Node` is never a slot that holds an `Integer`, so assigning to `a[...]`
  // does not change the index `positions[0]`, even for the next iteration.
  @SideEffectsOnly("#1[#2[0]]")
  static void assignElementIndexedByIntegerElement(Node[] a, Integer[] positions, int n) {
    for (int i = 0; i < n; i++) {
      a[positions[0]] = null;
    }
  }

  // `Integer` is a final class that does not implement `Runnable`, so a slot that holds a
  // `Runnable` is never a slot that holds an `Integer`.
  @SideEffectsOnly("#1[#2[0]]")
  static void assignInterfaceElementIndexedByIntegerElement(
      Runnable[] a, Integer[] positions, int n) {
    for (int i = 0; i < n; i++) {
      a[positions[0]] = null;
    }
  }

  // `a` might be `positions`, so assigning to `a[...]` might change the index `positions[0]` for
  // the next iteration.
  @SideEffectsOnly("#1[#2[0]]")
  static void assignObjectElementIndexedByIntegerElement(Object[] a, Integer[] positions, int n) {
    for (int i = 0; i < n; i++) {
      // :: error: (purity.incorrect.sideeffectsonly)
      a[positions[0]] = null;
    }
  }

  // The only assignment executes once, after it evaluates its own index, so it writes the element
  // that the annotation lists, even if `a` is `positions`.
  @SideEffectsOnly("#1[#2[0]]")
  static void assignObjectElementIndexedByIntegerElementOnce(Object[] a, Integer[] positions) {
    a[positions[0]] = null;
  }

  // Elements at different constant indexes are different slots, so assigning to `positions[1]`
  // does not change the index `positions[0]`.
  @SideEffectsOnly({"#2[1]", "#1[#2[0]]"})
  static void assignOtherIndexElementThenAssignElement(Node[] a, int[] positions) {
    positions[1] = 1;
    a[positions[0]] = null;
  }

  @SideEffectsOnly({"#2[0]", "#1[#2[0]]"})
  static void assignSameIndexElementThenAssignElement(Node[] a, int[] positions) {
    positions[0] = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[positions[0]] = null;
  }

  static class IntHolder {
    int[] data;
  }

  @SideEffectsOnly("#1")
  static void fill(int[] a) {
    a[0] = 1;
  }

  // A new array of primitives contains no object that existed before the call.
  @SideEffectsOnly("#1")
  static void reassignNewPrimitiveArrayThenCall(IntHolder p) {
    p.data = new int[1];
    fill(p.data);
  }

  static class NodeArrayHolder {
    Node[] data;
  }

  @SideEffectsOnly("#1")
  static void incrementFirst(Node[] a) {
    a[0].value++;
  }

  // A new array of references might contain an object that existed before the call.
  @SideEffectsOnly("#1")
  static void reassignNewReferenceArrayThenCall(NodeArrayHolder p) {
    p.data = new Node[] {SHARED};
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementFirst(p.data);
  }

  static class ObjectHolder {
    Object data;
  }

  @SideEffectsOnly("#1")
  static void fillObject(Object a) {}

  // What matters is the assigned array, not the declared type of the field.
  @SideEffectsOnly("#1")
  static void reassignNewPrimitiveArrayToObjectFieldThenCall(ObjectHolder p) {
    p.data = new int[1];
    fillObject(p.data);
  }

  @SideEffectsOnly("#1")
  static void reassignNewReferenceArrayToObjectFieldThenCall(ObjectHolder p) {
    p.data = new Node[] {SHARED};
    // :: error: (purity.incorrect.sideeffectsonly)
    fillObject(p.data);
  }

  // A local variable of type `Object` that always holds a new array of primitives.
  @SideEffectsOnly("#1")
  static void reassignPrimitiveArrayLocalToObjectFieldThenCall(ObjectHolder p, boolean b) {
    Object scratch = b ? new int[1] : new long[2];
    p.data = scratch;
    fillObject(p.data);
  }

  @SideEffectsOnly("#1")
  static void reassignMixedArrayLocalToObjectFieldThenCall(ObjectHolder p, boolean b) {
    Object scratch = b ? new int[1] : new Node[] {SHARED};
    p.data = scratch;
    // :: error: (purity.incorrect.sideeffectsonly)
    fillObject(p.data);
  }

  // Each result of the `switch` expression is a new array of primitives.
  @SideEffectsOnly("#1")
  static void reassignPrimitiveArraySwitchToObjectFieldThenCall(ObjectHolder p, int tag) {
    Object scratch =
        switch (tag) {
          case 0 -> new int[1];
          default -> {
            yield new long[2];
          }
        };
    p.data = scratch;
    fillObject(p.data);
  }

  @SideEffectsOnly("#1")
  static void reassignMixedArraySwitchToObjectFieldThenCall(ObjectHolder p, int tag) {
    Object scratch =
        switch (tag) {
          case 0 -> new int[1];
          default -> new Node[] {SHARED};
        };
    p.data = scratch;
    // :: error: (purity.incorrect.sideeffectsonly)
    fillObject(p.data);
  }

  // The value of an assignment expression is the assigned array.
  @SideEffectsOnly("#1")
  static void reassignPrimitiveArrayAssignmentToObjectFieldThenCall(ObjectHolder p) {
    Object scratch;
    p.data = (scratch = new int[1]);
    fillObject(p.data);
  }

  // A copy of a local variable that always holds a new array of primitives does too.
  @SideEffectsOnly("#1")
  static void reassignCopiedPrimitiveArrayLocalToObjectFieldThenCall(ObjectHolder p) {
    Object scratch = new int[1];
    Object copy = scratch;
    p.data = copy;
    fillObject(p.data);
  }

  // The value of the assignment expression is a new array of primitives, even though its static
  // type is `Object`.
  @SideEffectsOnly("#1")
  static void assignPrimitiveArrayAssignmentToObjectFieldThenCall(ObjectHolder p) {
    Object tmp;
    p.data = (tmp = new int[1]);
    fillObject(p.data);
  }

  @SideEffectsOnly("#1")
  static void assignReferenceArrayAssignmentToObjectFieldThenCall(ObjectHolder p) {
    Object tmp;
    p.data = (tmp = new Node[] {SHARED});
    // :: error: (purity.incorrect.sideeffectsonly)
    fillObject(p.data);
  }

  // The copy might hold an array that existed before the call.
  @SideEffectsOnly("#1")
  static void reassignCopiedMaybeExistingArrayLocalToObjectFieldThenCall(
      ObjectHolder p, int[] existing, boolean b) {
    Object scratch = b ? new int[1] : existing;
    Object copy = scratch;
    p.data = copy;
    // :: error: (purity.incorrect.sideeffectsonly)
    fillObject(p.data);
  }

  // A callee cannot modify a primitive value or a String.
  @SideEffectsOnly("#1")
  static void assignPrimitiveThenPass(Node p) {
    p.value = 1;
    fillObject(p.value);
  }

  static class GenericBox<T> {
    T contents;
    T[] array;
  }

  static class GenericBoxHolder {
    GenericBox<String> box;
  }

  @SideEffectsOnly("#1.contents")
  static void setContents(GenericBox<String> b) {
    b.contents = "x";
  }

  @SideEffectsOnly("#1.array[0]")
  static void setFirst(GenericBox<String> b) {
    b.array[0] = "x";
  }

  // The declared type of the field is `T`, but in a `GenericBox<String>` its value is a String.
  @SideEffectsOnly("#1")
  static void assignGenericFieldThenCallSetter(GenericBox<String> b) {
    b.contents = "y";
    setContents(b);
  }

  @SideEffectsOnly("#1")
  static void assignElementOfGenericFieldThenCallSetter(GenericBox<String> b) {
    b.array[0] = "y";
    setFirst(b);
  }

  // The callee assigns to `other.contents`.
  @SideEffectsOnly("#1")
  static void reassignThenCallGenericSetter(GenericBoxHolder h, GenericBox<String> other) {
    h.box = other;
    // :: error: (purity.incorrect.sideeffectsonly)
    setContents(h.box);
  }

  @SideEffectsOnly("#1.contents")
  static void incrementContents(GenericBox<Node> b) {
    b.contents.value++;
  }

  // The value of the generic field is a `Node`, which the callee can modify.
  @SideEffectsOnly("#1")
  static void assignMutableGenericFieldThenCall(GenericBox<Node> b) {
    b.contents = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementContents(b);
  }

  // The receiver's type is a type variable, whose upper bound determines the type of the field.
  @SideEffectsOnly("#1")
  static <B extends GenericBox<String>> void assignFieldOfBoundedReceiverThenCallSetter(B b) {
    b.contents = "y";
    setContents(b);
  }

  @SideEffectsOnly("#1")
  static <B extends GenericBox<Node>> void assignMutableFieldOfBoundedReceiverThenCall(B b) {
    b.contents = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementContents(b);
  }

  // The upper bound is an intersection type, one component of which has the field.
  @SideEffectsOnly("#1")
  static <B extends GenericBox<String> & Marker> void assignFieldOfIntersectionThenCallSetter(B b) {
    b.contents = "y";
    setContents(b);
  }

  @SideEffectsOnly("#1")
  static <B extends GenericBox<Node> & Marker> void assignMutableFieldOfIntersectionThenCall(B b) {
    b.contents = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementContents(b);
  }

  @SideEffectsOnly("#1.contents")
  static <T> void clearContents(GenericBox<T> b) {
    b.contents = null;
  }

  // The field's type is a type variable whose upper bound is immutable.
  @SideEffectsOnly("#1")
  static <S extends String> void assignImmutableBoundedFieldThenCall(GenericBox<S> b, S s) {
    b.contents = s;
    clearContents(b);
  }

  @SideEffectsOnly("#1")
  static <N extends Node> void assignMutableBoundedFieldThenCall(GenericBox<N> b, N n) {
    b.contents = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    clearContents(b);
  }

  static class StringHolder {
    String name;
  }

  @SideEffectsOnly("#1")
  static void assignStringThenPass(StringHolder p, String s) {
    p.name = s;
    fillObject(p.name);
  }

  @SideEffectsOnly("#1.value")
  static void setValue(Node n) {
    n.value = 1;
  }

  @SideEffectsOnly("#1")
  static void assignPrimitiveThenCallSetter(Node p) {
    p.value = 2;
    setValue(p);
  }

  // The callee assigns to `SHARED.value`, even though the type of `p.next.value` is primitive.
  @SideEffectsOnly("#1")
  static void reassignThenCallSetter(Node p) {
    p.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    setValue(p.next);
  }

  @SideEffectsOnly({"#1.next", "identity(#1.next)"})
  static void reassignThenWriteThroughIdentity(Node p) {
    p.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    identity(p.next).value++;
  }

  @SideEffectsOnly("identity(#1.next)")
  static void writeThroughIdentity(Node p) {
    identity(p.next).value++;
  }

  static final class GetterHolder {
    final Node node = new Node();
    Node next;
    Node other;

    @Pure
    Node getNode() {
      return node;
    }

    @Pure
    Node getNext() {
      return this.next;
    }
  }

  // A store that does not change the fields that a getter returns does not change its result.
  @SideEffectsOnly("#1.getNode()")
  static void assignThroughFieldGetter(GetterHolder h) {
    h.getNode().value = 1;
  }

  @SideEffectsOnly("#1")
  static void clearLabels(String[] labels) {
    labels[0] = null;
  }

  // No modifiable object is reached through an array of immutable objects, so the store to `p.next`
  // is not below `labels`.
  @SideEffectsOnly({"#1", "#2.next"})
  static void reassignThenClearImmutableArray(String[] labels, Node p, Node outside) {
    p.next = outside;
    clearLabels(labels);
  }

  static final class GlobalGetter {
    Node next;

    @Pure
    Node shared() {
      return SHARED;
    }

    @Pure
    Node getNext() {
      return this.next;
    }
  }

  // The getter returns a static field, which is not reached through its receiver.
  @SideEffectsOnly("#1")
  static void writeThroughAliasOfGlobalGetter(GlobalGetter p) {
    Node a = p.shared();
    // :: error: (purity.incorrect.sideeffectsonly)
    a.value++;
  }

  // The annotation lists the static field that the getter returns.
  @SideEffectsOnly("ReassignedFieldSeonly.SHARED")
  static void writeThroughGlobalGetterPermittingGlobal(GlobalGetter p) {
    p.shared().value++;
  }

  @SideEffectsOnly({"#1", "ReassignedFieldSeonly.SHARED"})
  static void writeThroughAliasOfGlobalGetterPermittingGlobal(GlobalGetter p) {
    Node a = p.shared();
    a.value++;
  }

  // The getter returns a field of its receiver, which is reached through its receiver.
  @SideEffectsOnly("#1")
  static void writeThroughAliasOfFieldGetter(GlobalGetter p) {
    Node a = p.getNext();
    a.value++;
  }

  // The getter returns `this.next`, so a store to another field does not change its result.
  @SideEffectsOnly({"#1.other", "#1.getNext()"})
  static void reassignOtherFieldThenWriteThroughQualifiedGetter(GetterHolder h) {
    h.other = SHARED;
    h.getNext().value++;
  }

  static class NodeBase {
    final Node node = new Node();
    Node marker;

    @Pure
    Node getNode() {
      return node;
    }
  }

  static final class FinalNodeHolder extends NodeBase {}

  // A call on a receiver of a final class runs the method that it inherits.
  @SideEffectsOnly({"#1.marker", "#1.getNode()"})
  static void assignNullThenAssignThroughInheritedGetter(FinalNodeHolder h) {
    h.marker = null;
    h.getNode().value = 1;
  }

  // The upper bound of the receiver's type is a final class.
  @SideEffectsOnly("#1")
  static <T extends FinalNodeHolder> void assignNullThenAssignThroughBoundedGetter(T h) {
    h.marker = null;
    h.getNode().value = 1;
  }

  @SideEffectsOnly("#1")
  static <T extends FinalNodeHolder, U extends T> void assignNullThenAssignThroughNestedBoundGetter(
      U h) {
    h.marker = null;
    h.getNode().value = 1;
  }

  // The upper bound of the receiver's type is not final, so the call might run an overriding
  // method.
  @SideEffectsOnly("#1")
  static <T extends NodeBase> void assignNullThenAssignThroughBoundedOverridableGetter(T h) {
    h.marker = null;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.getNode().value = 1;
  }

  interface Tag {}

  static final class FinalTaggedNodeHolder extends NodeBase implements Tag {}

  // A component of the upper bound of the receiver's type is a final class.
  @SideEffectsOnly("#1")
  static <T extends FinalTaggedNodeHolder & Tag>
      void assignNullThenAssignThroughIntersectionBoundedGetter(T h) {
    h.marker = null;
    h.getNode().value = 1;
  }

  // No component of the upper bound of the receiver's type is a final class.
  @SideEffectsOnly("#1")
  static <T extends NodeBase & Tag>
      void assignNullThenAssignThroughIntersectionBoundedOverridableGetter(T h) {
    h.marker = null;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.getNode().value = 1;
  }

  static class StableBase {
    Node stable = new Node();
    Node redirect;

    @Pure
    Node getNext() {
      return stable;
    }
  }

  static final class RedirectingChild extends StableBase {
    @Pure
    @Override
    Node getNext() {
      return redirect;
    }
  }

  @SideEffectsOnly("#1.getNext()")
  static void incrementThroughGetter(StableBase b) {
    b.getNext().value++;
  }

  // A call on a receiver of a final class runs the method that the class declares, if it overrides
  // the called method.
  @SideEffectsOnly("#1")
  static void reassignThenCallThroughOverridingGetter(RedirectingChild c) {
    c.redirect = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementThroughGetter(c);
  }

  // The same is true if the final class is the upper bound of the receiver's type.
  @SideEffectsOnly("#1")
  static <T extends RedirectingChild> void reassignThenCallThroughBoundedOverridingGetter(T c) {
    c.redirect = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementThroughGetter(c);
  }

  @SideEffectsOnly({"#1.marker", "#1.getNode()"})
  static void assignNullThenAssignThroughOverridableGetter(NodeBase h) {
    h.marker = null;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.getNode().value = 1;
  }

  @SideEffectsOnly({"#1.next", "#1.getNext()"})
  static void reassignThenWriteThroughFieldGetter(GetterHolder h) {
    h.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.getNext().value++;
  }

  // A store to a field that a getter does not return does not change the getter's result.
  @SideEffectsOnly({"#1.other", "#1.getNext()"})
  static void reassignOtherThenWriteThroughFieldGetter(GetterHolder h) {
    h.other = SHARED;
    h.getNext().value++;
  }

  static class Picker {
    Node next;

    @Pure
    Node pick() {
      return next == null ? SHARED : next;
    }
  }

  // Assigning `null` can change what a method returns.
  @SideEffectsOnly({"#1.next", "#1.pick()"})
  static void assignNullThenWriteThroughPick(Picker p) {
    p.next = null;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.pick().value++;
  }

  static class RowHolder {
    Node[][] rows;
  }

  // A slot that holds a `Node` is never a slot that holds a `Node[]`, so assigning to
  // `p.rows[0][0]` does not change which array `p.rows[0]` denotes.
  @SideEffectsOnly("#1")
  static void assignElementOfRowThenWriteOtherElement(RowHolder p, Node shared) {
    p.rows[0][0] = shared;
    p.rows[0][1].value++;
  }

  // A slot that holds an `int` is never a slot that holds an array, so assigning to `a[0][0]` does
  // not change which array `a[0]` denotes, even for the next iteration.
  @SideEffectsOnly("#1")
  static void writeElementOfPrimitiveArrayOfArrays(int[][] a, int n) {
    for (int i = 0; i < n; i++) {
      a[0][0] = 1;
    }
  }

  // A `Node[]` is never a `Node[][]`, so assigning to `a[0][0]` does not change which array `a[0]`
  // denotes.
  @SideEffectsOnly("#1")
  static void writeElementsOfNodeArrayOfArrays(Node[][] a) {
    a[0][0] = SHARED;
    a[0][1] = null;
  }

  // `a[0]` might be `a` itself, so assigning to `a[0][0]` might change which array `a[0]` denotes
  // in the next iteration.
  @SideEffectsOnly("#1")
  static void writeElementOfObjectArrayOfArrays(Object[][] a, Object[] other, int n) {
    for (int i = 0; i < n; i++) {
      // :: error: (purity.incorrect.sideeffectsonly)
      a[0][0] = other;
    }
  }

  // A slot that holds a `Node` is never a slot that holds an `Integer`, because `Integer` is final
  // and is not a `Node`.  So assigning to `b[0]` does not change which object `a[0]` denotes.
  @SideEffectsOnly({"#1", "#2"})
  static void assignIntegerElementThenWriteThroughNodeElement(Node[] a, Integer[] b, Integer q) {
    b[0] = q;
    a[0].value++;
  }

  // An `Object[]` might be the same array as a `Node[]`.
  @SideEffectsOnly({"#1", "#2"})
  static void assignObjectElementThenWriteThroughNodeElement(Node[] a, Object[] b, Node q) {
    b[0] = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[0].value++;
  }

  interface Marker {}

  // A subclass of `Node` might implement `Marker`, so a `Marker[]` might be the same array.
  @SideEffectsOnly({"#1", "#2"})
  static void assignInterfaceElementThenWriteThroughNodeElement(Node[] a, Marker[] b, Marker q) {
    b[0] = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[0].value++;
  }

  // Assigning `null` does not redirect a field access.
  @SideEffectsOnly("#1")
  static void assignNullThenWriteThroughField(Node p) {
    p.next = null;
    p.next.value++;
  }

  // Assigning to one element does not change another element.
  @SideEffectsOnly("#1")
  static void assignElementThenWriteThroughOtherElement(Node[] nodes) {
    nodes[0] = SHARED;
    nodes[1].value++;
  }

  @SideEffectsOnly("#1")
  static void assignElementThenWriteThroughVariableElement(Node[] nodes, int k) {
    nodes[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    nodes[k].value++;
  }

  // An assignment expression whose right-hand side is `null` always evaluates to `null`.
  @SideEffectsOnly("#1")
  static void assignNullAssignmentThenWriteThroughField(Node p) {
    Node nil;
    Node copy = (nil = null);
    p.next = copy;
    p.next.next.value++;
  }

  // The value of an assignment expression is the value of its right-hand side.
  @SideEffectsOnly("#1")
  static void assignNewAssignmentThenWriteThroughField(Node p) {
    Node tmp;
    Node local = (tmp = new Node());
    p.next = local;
    p.next.value++;
  }

  @SideEffectsOnly("#1")
  static void assignExistingAssignmentThenWriteThroughField(Node p, Node q) {
    Node tmp;
    Node local = (tmp = q);
    p.next = local;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.next.value++;
  }

  // `scratch` and `tmp` are the same array, so `scratch` holds `SHARED`.
  @SideEffectsOnly("#1")
  static void assignElementThroughOtherNameThenCall(Node p) {
    Node[] tmp;
    Node[] scratch = (tmp = new Node[1]);
    tmp[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementFirst(scratch);
  }

  // `scratch` and `p.children` are the same array, even though the type of the conditional
  // expression is `Object` rather than an array type.
  @SideEffectsOnly("#1")
  static void assignElementThroughWidenedConditionalThenCall(Node p, boolean b) {
    Node[] scratch = (p.children = (Node[]) (b ? (Object) new Node[1] : new Node[1]));
    p.children[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementFirst(scratch);
  }

  // Only a nested branch is an array of references.
  @SideEffectsOnly("#1")
  static void assignElementThroughNestedConditionalThenCall(Node p, boolean b, boolean c) {
    Node[] scratch = (p.children = (Node[]) (b ? null : (c ? (Object) new Node[1] : null)));
    p.children[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementFirst(scratch);
  }

  // No branch is an array of references.
  @SideEffectsOnly("#1")
  static void assignConditionalWithoutReferenceArrayThenCall(ObjectHolder p, boolean b) {
    Object scratch = (p.data = b ? (Object) new int[1] : new Node());
    fillObject(scratch);
  }

  // `scratch` is a new array, so assigning to its element is not visible to the caller, even though
  // the element then holds `SHARED`, which existed before the call.
  @SideEffectsOnly("#1")
  static void assignElementOfFreshArray(Node p, boolean b) {
    Node[] scratch = b ? new Node[1] : null;
    if (scratch != null) {
      scratch[0] = SHARED;
    }
  }

  // The callee modifies `SHARED`.
  @SideEffectsOnly("#1")
  static void assignElementOfFreshArrayThenCall(Node p) {
    Node[] scratch = new Node[1];
    scratch[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementFirst(scratch);
  }

  // A callee may modify a new array if each value that is assigned to an element is new or null.
  @SideEffectsOnly("#1")
  static void assignNewElementOfFreshArrayThenCall(Node p) {
    Node[] scratch = new Node[2];
    scratch[0] = new Node();
    scratch[1] = null;
    incrementFirst(scratch);
  }

  // The same is true for a local variable that always holds a new object or null.
  @SideEffectsOnly("#1")
  static void assignFreshLocalElementOfFreshArrayThenCall(Node p) {
    Node fresh = new Node();
    Node empty = null;
    Node emptyCopy = empty;
    Node[] scratch = new Node[2];
    scratch[0] = fresh;
    scratch[1] = emptyCopy;
    incrementFirst(scratch);
  }

  // `maybeFresh` might hold an object that existed before the call.
  @SideEffectsOnly("#1")
  static void assignReassignedLocalElementOfFreshArrayThenCall(Node p, Node q) {
    Node maybeFresh = new Node();
    Node[] scratch = new Node[1];
    scratch[0] = maybeFresh;
    maybeFresh = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementFirst(scratch);
  }

  @SideEffectsOnly("#1")
  static void incrementNextOfFirst(Node[] a) {
    a[0].next.value++;
  }

  // `child` is a new object, but its field holds `SHARED`, so `scratch` reaches an object that
  // existed before the call.
  @SideEffectsOnly("#1")
  static void assignFreshLocalWithSharedFieldToElementThenCall(Node p) {
    Node child = new Node();
    Node[] scratch = new Node[1];
    scratch[0] = child;
    child.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementNextOfFirst(scratch);
  }

  @SideEffectsOnly("#1")
  static void assignFreshLocalWithNewFieldToElementThenCall(Node p) {
    Node child = new Node();
    Node[] scratch = new Node[1];
    scratch[0] = child;
    child.next = new Node();
    incrementNextOfFirst(scratch);
  }

  @SideEffectsOnly("#1")
  static void incrementFirstOfFirst(Node[][] a) {
    a[0][0].value++;
  }

  @SideEffectsOnly("#1")
  static void assignFreshArrayElementOfFreshArrayThenCall(Node p) {
    Node[] row = new Node[1];
    Node[][] scratch = new Node[1][];
    scratch[0] = row;
    row[0] = new Node();
    incrementFirstOfFirst(scratch);
  }

  // `row` holds `SHARED`, so `scratch` reaches an object that existed before the call.
  @SideEffectsOnly("#1")
  static void assignNonFreshArrayElementOfFreshArrayThenCall(Node p) {
    Node[] row = new Node[1];
    Node[][] scratch = new Node[1][];
    scratch[0] = row;
    row[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementFirstOfFirst(scratch);
  }

  // The initializer puts `SHARED` in `row`, just as an assignment to an element does.
  @SideEffectsOnly("#1")
  static void assignInitializedArrayElementOfFreshArrayThenCall(Node p) {
    Node[] row = new Node[] {SHARED};
    Node[][] scratch = new Node[1][];
    scratch[0] = row;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementFirstOfFirst(scratch);
  }

  @SideEffectsOnly("#1")
  static void assignNewlyInitializedArrayElementOfFreshArrayThenCall(Node p) {
    Node[] row = new Node[] {new Node()};
    Node[][] scratch = new Node[1][];
    scratch[0] = row;
    incrementFirstOfFirst(scratch);
  }

  // `p.children` and `row` are the same array, so `row` holds `SHARED`, and `scratch` reaches it.
  @SideEffectsOnly("#1")
  static void assignElementThroughFieldThenCallWithContainer(Node p) {
    Node[] row = new Node[1];
    Node[][] scratch = new Node[1][];
    scratch[0] = row;
    p.children = row;
    p.children[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementFirstOfFirst(scratch);
  }

  @SideEffectsOnly("#1")
  static void incrementNext(Node n) {
    n.next.value++;
  }

  // The constructor stores `SHARED` in the new object, whether the `new` expression is the
  // initializer itself or the right-hand side of an assignment expression.
  @SideEffectsOnly("#1")
  static void callWithNewObjectThatHoldsShared(Node p) {
    Node tmp;
    Node direct = new Node(SHARED);
    Node assigned = (tmp = new Node(SHARED));
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementNext(direct);
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementNext(assigned);
  }

  // Assigning to a field of the new object is not visible to the caller, but the callee modifies
  // `shared`.
  @SideEffectsOnly("#1")
  static void assignFieldOfNewObjectThenCall(Node p, Node shared) {
    Node direct = new Node();
    direct.next = shared;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementNext(direct);
    Node assigned = (p.next = new Node());
    assigned.next = shared;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementNext(assigned);
  }

  // A primitive value is not an object, so an array of primitives remains fresh.
  @SideEffectsOnly("#1")
  static void assignPrimitiveElementOfFreshArray(Node p, int i) {
    int[] counts = new int[1];
    counts[0] = i;
  }

  @SideEffectsOnly("#1")
  static void compoundAssignElementOfFreshArray(Node p) {
    int[] counts = new int[1];
    counts[0] += 1;
  }

  // A static field is part of the state of the class that declares it.
  @SideEffectsOnly("Node.class")
  static void assignStaticFieldOfListedClass() {
    Node.global = null;
  }

  @SideEffectsOnly("#1")
  static void assignStaticFieldThroughParameter(Node p) {
    // :: error: (purity.incorrect.sideeffectsonly)
    p.global = null;
  }

  static class Link {
    int value;
    Link next;

    // The object under construction is not an argument of the constructor.
    @SideEffectsOnly("#1")
    Link(Link p) {
      this.next = p;
      p.next.value++;
    }

    @SideEffectsOnly("#1")
    Link(Link p, int unused) {
      this.next = p;
      // This modifies `p`, which the annotation permits.
      this.next.value++;
    }

    // Within a constructor, an unqualified `this` is the object under construction, which did not
    // exist before the call.
    @SideEffectsOnly("this")
    Link() {
      this.next = this;
      this.next.value = 1;
    }

    // `Link.this` is the same object as an unqualified `this`.
    @SideEffectsOnly("#1.next")
    Link(Link p, boolean unused) {
      p.next = Link.this;
      p.next.value++;
    }

    @SideEffectsOnly("this")
    Link(char unused) {
      this.next = Link.this;
      this.next.value = 1;
    }

    // The value of the assignment expression is the object under construction.
    @SideEffectsOnly("this")
    Link(short unused) {
      Link me;
      this.next = (me = this);
      this.next.value = 1;
    }

    // A local variable that always holds the object under construction is as good as `this`.
    @SideEffectsOnly("this")
    Link(long unused) {
      Link self = this;
      this.next = self;
      this.next.value = 1;
    }

    // The local variable might hold an object that existed before the call.
    @SideEffectsOnly("this")
    Link(long unused, Link other) {
      Link self = unused == 0 ? this : other;
      this.next = self;
      // :: error: (purity.incorrect.sideeffectsonly)
      this.next.value = 1;
    }

    // Each result of the `switch` expression is the object under construction.
    @SideEffectsOnly("this")
    Link(String tag) {
      this.next =
          switch (tag) {
            case "a" -> this;
            default -> {
              yield Link.this;
            }
          };
      this.next.value = 1;
    }

    // One result of the `switch` expression existed before the call.
    @SideEffectsOnly("this")
    Link(String tag, Link other) {
      this.next =
          switch (tag) {
            case "a" -> this;
            default -> other;
          };
      // :: error: (purity.incorrect.sideeffectsonly)
      this.next.value = 1;
    }

    // Each branch is either the object under construction or `null`.
    @SideEffectsOnly("this")
    Link(boolean b) {
      this.next = b ? this : null;
      if (b) {
        this.next.value = 1;
      }
    }
  }

  // In a non-static member class, `InnerLink.this` is the object under construction, not an
  // enclosing instance.
  class InnerLink {
    int value;
    InnerLink next;

    @SideEffectsOnly("this")
    InnerLink() {
      this.next = InnerLink.this;
      this.next.value = 1;
    }

    // The object under construction is not an argument of the constructor.
    @SideEffectsOnly("#1")
    InnerLink(InnerLink p) {
      this.next = p;
      p.next.value++;
    }

    @SideEffectsOnly("#1")
    InnerLink(InnerLink p, int unused) {
      this.next = p;
      // This modifies `p`, which the annotation permits.
      this.next.value++;
    }
  }

  // No enclosing instance is an `InnerLink`, so the receiver of an unqualified inherited field is
  // the object under construction, which is not an argument of the constructor.
  class InnerLinkChild extends InnerLink {
    @SideEffectsOnly("#1")
    InnerLinkChild(InnerLink p, InnerLink q) {
      p.next = q;
      next.value = 1;
    }

    @SideEffectsOnly({"#1", "#2"})
    InnerLinkChild(InnerLink p, InnerLink q, InnerLink r) {
      p.next = r;
      // :: error: (purity.incorrect.sideeffectsonly)
      q.next.value = 1;
    }
  }

  static class LinkWithMethod {
    LinkWithMethod next;

    @SideEffectsOnly("this")
    LinkWithMethod() {}

    @SideEffectsOnly("this")
    void touch() {}
  }

  // A call to a superclass constructor runs before the constructor's assignments, so it cannot
  // modify an object that one of them stores.
  static class LinkChild extends LinkWithMethod {
    @SideEffectsOnly("#1")
    LinkChild(LinkWithMethod p, LinkWithMethod q) {
      p.next = q;
    }

    @SideEffectsOnly("#1")
    LinkChild(LinkWithMethod p, LinkWithMethod q, int unused) {
      super();
      p.next = q;
    }

    @SideEffectsOnly("this")
    LinkChild(LinkWithMethod q) {
      this.next = q;
      // This might modify `q`.
      // :: error: (purity.incorrect.sideeffectsonly)
      touch();
    }
  }

  static class QualifierOwner {
    static final QualifierOwner ROOT = new QualifierOwner();
    static final QualifierOwner OTHER = new QualifierOwner();

    int value;
    QualifierOwner next;

    @SideEffectFree
    QualifierOwner() {}

    class Part {
      @SideEffectsOnly("QualifierOwner.this")
      Part() {
        QualifierOwner.this.next.value++;
      }
    }
  }

  static class QualifiedSuperCall extends QualifierOwner.Part {
    // The assignment in the qualifier runs before the superclass constructor, which therefore
    // modifies `OTHER.value`.
    @SideEffectsOnly("QualifierOwner.ROOT")
    QualifiedSuperCall() {
      // :: error: (purity.incorrect.sideeffectsonly)
      (QualifierOwner.ROOT.next = QualifierOwner.OTHER).ROOT.super();
    }

    // The assignment runs after the superclass constructor.
    @SideEffectsOnly("QualifierOwner.ROOT")
    QualifiedSuperCall(int unused) {
      QualifierOwner.ROOT.super();
      QualifierOwner.ROOT.next = QualifierOwner.OTHER;
    }

    // The cast does not perform an assignment.
    @SideEffectsOnly("QualifierOwner.ROOT")
    QualifiedSuperCall(String unused) {
      ((QualifierOwner) QualifierOwner.ROOT).super();
      QualifierOwner.ROOT.next = QualifierOwner.OTHER;
    }
  }

  // The enclosing instance might be an argument of the constructor, even if the class of the object
  // under construction is a subclass of the class of the enclosing instance.
  static class EnclosingLink {
    int value;
    EnclosingLink next;

    @SideEffectFree
    EnclosingLink() {}

    class InnerSubLink extends EnclosingLink {
      @SideEffectsOnly({"#1", "EnclosingLink.this"})
      InnerSubLink(EnclosingLink p, EnclosingLink q) {
        EnclosingLink.this.next = q;
        // :: error: (purity.incorrect.sideeffectsonly)
        p.next.value++;
      }

      // The superclass constructor is passed the object under construction, but that object is
      // still
      // not an argument of this constructor.
      @SideEffectsOnly("#1")
      InnerSubLink(EnclosingLink p) {
        this.next = p;
        p.next.value++;
      }
    }
  }

  // An enclosing instance existed before the call.
  class OwnedLink {
    ReassignedFieldSeonly owner;

    @SideEffectsOnly("this")
    OwnedLink() {
      this.owner = ReassignedFieldSeonly.this;
      // :: error: (purity.incorrect.sideeffectsonly)
      this.owner.count = 1;
    }
  }

  Node enclosingNode;

  class EnclosingNodeResetter {
    @SideEffectsOnly("ReassignedFieldSeonly.this.enclosingNode")
    void reset(Node q) {
      ReassignedFieldSeonly.this.enclosingNode = q;
    }
  }

  // At the call, the field of the receiver's enclosing instance is overapproximated by the receiver
  // `r`, which the annotation lists.  The call might still assign that field, which might be
  // `this.enclosingNode`.
  @SideEffectsOnly({"#1", "this.enclosingNode"})
  void callReassignEnclosingFieldThenWrite(EnclosingNodeResetter r, Node q) {
    r.reset(q);
    // :: error: (purity.incorrect.sideeffectsonly)
    this.enclosingNode.value++;
  }

  // A getter that returns a class literal is not treated as returning a field.  The checker treats
  // a store as possibly changing its result, which is conservative.
  static final class KindHolder {
    Node marker;

    @Pure
    Class<?> kind() {
      return KindHolder.class;
    }
  }

  @SideEffectsOnly("#1")
  static void touchKind(Class<?> c) {}

  @SideEffectsOnly("#1")
  static void assignThenPassClassLiteralGetter(KindHolder h, Node o) {
    h.marker = o;
    // :: error: (purity.incorrect.sideeffectsonly)
    touchKind(h.kind());
  }

  interface Slots {
    @Pure
    default int slot() {
      return 0;
    }
  }

  static final class DefaultSlotted implements Slots {
    Node marker;
    Node[] items;
  }

  // A call on a receiver of a final class runs the default method that the class inherits.
  @SideEffectsOnly({"#1.marker", "#1.items[#1.slot()]"})
  static void assignNullThenAssignDefaultSlot(DefaultSlotted h) {
    h.marker = null;
    h.items[h.slot()] = null;
  }

  static final class Selector {
    @Pure
    int slot() {
      return 0;
    }
  }

  static class SelectorHolder {
    Selector selector;
    Node[] items;
  }

  static final class ArraySlotted {
    Node marker;
    Node[] items;
    final int[] slots = new int[1];

    @Pure
    int slot() {
      return slots[0];
    }
  }

  // A store to another field does not change an element of an array that a getter returns.
  @SideEffectsOnly({"#1.marker", "#1.items[#1.slot()]"})
  static void assignMarkerThenAssignArraySlot(ArraySlotted h) {
    h.marker = null;
    h.items[h.slot()] = null;
  }

  // A store to that element does.
  @SideEffectsOnly({"#1.slots", "#1.items[#1.slot()]"})
  static void assignArraySlotThenAssignItem(ArraySlotted h) {
    h.slots[0] = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.items[h.slot()] = null;
  }

  // A store to an element of an array that might be the same one does too.
  @SideEffectsOnly({"#1.marker", "#2", "#1.items[#1.slot()]"})
  static void assignAliasedSlotThenAssignItem(ArraySlotted h, int[] other) {
    other[0] = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.items[h.slot()] = null;
  }

  static final class ArrayBox<T> {
    T[] contents;

    @Pure
    T first() {
      return contents[0];
    }
  }

  // The getter returns an element of a `Node[]`, which is never an element of an `Integer[]`.
  @SideEffectsOnly({"#1", "#2"})
  static void assignIntegerElementThenWriteThroughGenericGetter(
      ArrayBox<Node> box, Integer[] b, Integer q) {
    b[0] = q;
    box.first().value++;
  }

  @SideEffectsOnly({"#1", "#2"})
  static void assignNodeElementThenWriteThroughGenericGetter(ArrayBox<Node> box, Node[] b, Node q) {
    b[0] = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    box.first().value++;
  }

  // A method that always returns the same literal does so whatever its receiver is.
  @SideEffectsOnly({"#1.selector", "#1.items[#1.selector.slot()]"})
  static void reassignSelectorThenAssignConstantSlot(SelectorHolder h, Selector s) {
    h.selector = s;
    h.items[h.selector.slot()] = null;
  }

  static class OuterBase extends Base {
    // An `InnerBase` cannot be an `OuterBase`, so its `this` is not `OuterBase.this`.
    class InnerBase extends Base {
      @SideEffectsOnly({"this", "OuterBase.this.next"})
      void assignOuterThenWriteThroughThis(Node shared) {
        OuterBase.this.next = shared;
        this.next.value++;
      }

      @SideEffectsOnly({"this", "OuterBase.this.next"})
      void assignThisThenWriteThroughThis(Node shared) {
        this.next = shared;
        // :: error: (purity.incorrect.sideeffectsonly)
        this.next.value++;
      }

      // A method may modify an enclosing instance through `this`, so permission to modify `this`
      // is permission to modify `OuterBase.this`.
      @SideEffectsOnly("this")
      void assignOuterWithOnlyThisPermitted() {
        OuterBase.this.next = null;
      }

      @SideEffectsOnly("this")
      void assignThisWithOnlyThisPermitted() {
        this.next = null;
      }

      // Permission to modify `this.next` is not permission to modify `OuterBase.this.next`.
      @SideEffectsOnly("this.next")
      void assignOuterWithOnlyThisNextPermitted() {
        this.next = null;
        // :: error: (purity.incorrect.sideeffectsonly)
        OuterBase.this.next = null;
      }

      @SideEffectsOnly("this.next")
      void writeThroughOuterWithOnlyThisNextPermitted() {
        this.next.value++;
        // :: error: (purity.incorrect.sideeffectsonly)
        OuterBase.this.next.value++;
      }

      // A constructor may modify the object under construction, but not an enclosing instance,
      // which existed before the call.
      @SideEffectsOnly("#1")
      InnerBase(Node allowed) {
        this.next = null;
        // :: error: (purity.incorrect.sideeffectsonly)
        OuterBase.this.next = null;
      }

      @SideEffectsOnly("this")
      InnerBase(Node allowed, int unused) {
        next = null;
        // :: error: (purity.incorrect.sideeffectsonly)
        OuterBase.this.next.value++;
      }

      @SideEffectsOnly("OuterBase.this")
      InnerBase(Node allowed, boolean unused) {
        this.next = null;
        OuterBase.this.next = null;
      }

      // `InnerBase` inherits `next`, so the receiver of an unqualified `next` is an `InnerBase`
      // (JLS 15.11.1), not `OuterBase.this`, and an `InnerBase` cannot be a `Right`.
      @SideEffectsOnly({"this", "#1"})
      void assignInheritedThenWriteThroughRight(Right right) {
        next = SHARED;
        right.next.value++;
      }

      @SideEffectsOnly({"this", "#1"})
      void assignRightThenWriteThroughInherited(Right right) {
        right.next = SHARED;
        next.value++;
      }
    }
  }

  static class AnonymousOuter extends Base {
    // `AnonymousOuter.this` is an enclosing instance of a `Member`, even though an anonymous class
    // is between them, and it might be an `AnonymousOuterChild`.
    Object makeMember() {
      return new Object() {
        class Member extends AnonymousOuter {
          @SideEffectsOnly({"#1", "AnonymousOuter.this.next"})
          void assignThenWriteThroughOuter(AnonymousOuterChild c) {
            c.next = SHARED;
            // :: error: (purity.incorrect.sideeffectsonly)
            AnonymousOuter.this.next.value++;
          }
        }
      };
    }
  }

  static class AnonymousOuterChild extends AnonymousOuter {}

  // The enclosing instance of an `InnerLeft` is a `ReassignedFieldSeonly`, which is not a `Base`,
  // so the receiver of an unqualified inherited field is an `InnerLeft`, which cannot be a `Right`.
  class InnerLeft extends Base {
    @SideEffectsOnly({"this", "#1"})
    void assignInheritedThenWriteThroughRight(Right right) {
      next = SHARED;
      right.next.value++;
    }

    @SideEffectsOnly({"this", "#1"})
    void assignThisInheritedThenWriteThroughRight(Right right) {
      this.next = SHARED;
      right.next.value++;
    }
  }

  static final class GettableChild extends Gettable {
    int count;

    // The receiver of the unqualified call is a `GettableChild`, which is final, so the call runs
    // the inherited `getNext()`, which returns `next`.  Incrementing `count` does not change it.
    @SideEffectsOnly("this")
    void incrementThenWriteThroughInheritedGetter() {
      count++;
      getNext().value++;
    }

    @SideEffectsOnly("this")
    void incrementThenWriteThroughQualifiedInheritedGetter() {
      count++;
      this.getNext().value++;
    }
  }

  static final class Table {
    static int SLOT = 0;

    @Pure
    int slot() {
      return SLOT;
    }
  }

  static class TableHolder {
    Table holder;
    Node[] items;
  }

  // A method that returns a static field does so whatever its receiver is.
  @SideEffectsOnly({"#1.holder", "#1.items[#1.holder.slot()]"})
  static void reassignHolderThenAssignStaticSlot(TableHolder p, Table replacement) {
    p.holder = replacement;
    p.items[p.holder.slot()] = null;
  }

  @SideEffectsOnly({"Table.class", "#1.items[#1.holder.slot()]"})
  static void assignStaticSlotThenAssignSlot(TableHolder p) {
    Table.SLOT = 1;
    // :: error: (purity.incorrect.sideeffectsonly)
    p.items[p.holder.slot()] = null;
  }

  static final class SharedNodeSource {
    @Pure
    Node node() {
      return SHARED;
    }
  }

  static class SourceHolder {
    SharedNodeSource source;
  }

  // A method that returns a static field does so whatever its receiver is, even when the call is
  // the receiver of a field access.
  @SideEffectsOnly({"#1.source", "#1.source.node().next"})
  static void reassignSourceThenWriteThroughStaticGetter(
      SourceHolder p, SharedNodeSource replacement) {
    p.source = replacement;
    p.source.node().next.value++;
  }

  static final class QualifiedThisHolder {
    Node marker;
    Node[] items;
    int index;

    @Pure
    int slot() {
      return QualifiedThisHolder.this.index;
    }
  }

  // `C.this`, within a method of `C`, is the method's receiver.
  @SideEffectsOnly({"#1.marker", "#1.items[#1.slot()]"})
  static void assignNullThenAssignQualifiedThisSlot(QualifiedThisHolder p) {
    p.marker = null;
    p.items[p.slot()] = null;
  }

  @Pure
  static boolean observe(Object o) {
    return o == null;
  }

  // A store to a field of the object under construction does not change what a method of an object
  // that existed before the call returns, unless that object might reach the object under
  // construction.
  static class Marked {
    Node marker;
    Node initialized = null;

    @SideEffectsOnly("#1.getNext()")
    Marked(Gettable p) {
      this.marker = null;
      p.getNext().value++;
    }

    @SideEffectsOnly("#1.getNext()")
    Marked(Gettable p, String unused) {
      this.marker = new Node();
      p.getNext().value++;
    }

    @SideEffectsOnly("#1.getNext()")
    Marked(Gettable p, boolean unused) {
      this.marker = null;
      observe(this);
      // :: error: (purity.incorrect.sideeffectsonly)
      p.getNext().value++;
    }

    @SideEffectsOnly("#1.getNext()")
    Marked(Gettable p, int unused) {
      marker = null;
      observe(Marked.this);
      // :: error: (purity.incorrect.sideeffectsonly)
      p.getNext().value++;
    }
  }

  static class MarkedBase {
    @SideEffectFree
    MarkedBase() {}
  }

  // The constructor of a superclass is passed the object under construction.
  static class MarkedChild extends MarkedBase {
    Node marker;

    @SideEffectsOnly("#1.getNext()")
    MarkedChild(Gettable p) {
      this.marker = null;
      // :: error: (purity.incorrect.sideeffectsonly)
      p.getNext().value++;
    }
  }

  // Neither write changes `h.next`.
  @SideEffectsOnly("#1")
  static void writeThenWriteThroughUnattributedGetter(ReassignedFieldSeonlyLaterHolder h) {
    h.value++;
    h.getNext().value++;
    h.getThisNext().value++;
  }

  @SideEffectsOnly("#1")
  static void reassignThenWriteThroughUnattributedGetter(
      ReassignedFieldSeonlyLaterHolder h, ReassignedFieldSeonlyLaterHolder other) {
    h.next = other;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.getNext().value++;
  }

  static class QualifierHolder {
    int value;
    QualifierHolder next;

    class Part {
      @SideEffectFree
      Part() {}
    }
  }

  static class ParameterQualifiedSuperCall extends QualifierHolder.Part {
    // The qualifier of the superclass constructor call assigns `p.next`.
    @SideEffectsOnly("#1.next")
    ParameterQualifiedSuperCall(QualifierHolder p, QualifierHolder q) {
      (p.next = q).super();
      // :: error: (purity.incorrect.sideeffectsonly)
      p.next.value++;
    }

    @SideEffectsOnly("#1.next")
    ParameterQualifiedSuperCall(QualifierHolder p) {
      p.super();
      p.next.value++;
    }
  }
}

// javac attributes this class after it attributes `ReassignedFieldSeonly`, so the checker reads the
// bodies of these getters before they have been attributed.
final class ReassignedFieldSeonlyLaterHolder {
  int value;
  ReassignedFieldSeonlyLaterHolder next;

  @Pure
  ReassignedFieldSeonlyLaterHolder getNext() {
    return next;
  }

  @Pure
  ReassignedFieldSeonlyLaterHolder getThisNext() {
    return this.next;
  }
}
