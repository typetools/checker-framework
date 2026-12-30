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
    static Node global;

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

    @SideEffectsOnly("this")
    void nestedAssignsEnclosingField() {
      class Sub extends Linked {
        void reset(Node x) {
          Linked.this.node = x;
        }
      }
      // :: error: (purity.incorrect.sideeffectsonly)
      this.node.value++;
    }

    @SideEffectsOnly("this")
    void localAssignsEnclosingField() {
      class Setter {
        void set(Node x) {
          node = x;
        }
      }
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
    void nestedAssignsThroughCapturedField() {
      Linked outer = this;
      class Local {
        final Linked owner = outer;

        void reset(Node x) {
          this.owner.node = x;
        }
      }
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

  // A slot that holds a `Node` is never a slot that holds an `int`, so assigning to `a[...]` does
  // not change the index `positions[0]`.
  @SideEffectsOnly("#1[#2[0]]")
  static void assignElementIndexedByPrimitiveElement(Node[] a, int[] positions) {
    a[positions[0]] = null;
  }

  // A slot that holds a `Node` is never a slot that holds an `Integer`, so assigning to `a[...]`
  // does not change the index `positions[0]`.
  @SideEffectsOnly("#1[#2[0]]")
  static void assignElementIndexedByIntegerElement(Node[] a, Integer[] positions) {
    a[positions[0]] = null;
  }

  // `Integer` is a final class that does not implement `Runnable`, so a slot that holds a
  // `Runnable` is never a slot that holds an `Integer`.
  @SideEffectsOnly("#1[#2[0]]")
  static void assignInterfaceElementIndexedByIntegerElement(Runnable[] a, Integer[] positions) {
    a[positions[0]] = null;
  }

  // `a` might be `positions`, so assigning to `a[...]` might change the index `positions[0]`.
  @SideEffectsOnly("#1[#2[0]]")
  static void assignObjectElementIndexedByIntegerElement(Object[] a, Integer[] positions) {
    // :: error: (purity.incorrect.sideeffectsonly)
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
  // not change which array `a[0]` denotes.
  @SideEffectsOnly("#1")
  static void writeElementOfPrimitiveArrayOfArrays(int[][] a) {
    a[0][0] = 1;
  }

  // `a[0]` might be `a` itself, so assigning to `a[0][0]` might change which array `a[0]` denotes.
  @SideEffectsOnly("#1")
  static void writeElementOfObjectArrayOfArrays(Object[][] a, Object[] other) {
    // :: error: (purity.incorrect.sideeffectsonly)
    a[0][0] = other;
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
    // :: error: (purity.incorrect.sideeffectsonly)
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

  // `scratch` is a new array, but it holds `SHARED`, which existed before the call.  Therefore, the
  // checker does not treat `scratch` as fresh.
  @SideEffectsOnly("#1")
  static void assignElementOfFreshArray(Node p, boolean b) {
    Node[] scratch = b ? new Node[1] : null;
    if (scratch != null) {
      // :: error: (purity.incorrect.sideeffectsonly)
      scratch[0] = SHARED;
    }
  }

  // The callee modifies `SHARED`.
  @SideEffectsOnly("#1")
  static void assignElementOfFreshArrayThenCall(Node p) {
    Node[] scratch = new Node[1];
    // :: error: (purity.incorrect.sideeffectsonly)
    scratch[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementFirst(scratch);
  }

  // An array remains fresh if each value that is assigned to an element is new or null.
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
    // :: error: (purity.incorrect.sideeffectsonly)
    scratch[0] = maybeFresh;
    maybeFresh = q;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementFirst(scratch);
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
    // :: error: (purity.incorrect.sideeffectsonly)
    scratch[0] = row;
    // :: error: (purity.incorrect.sideeffectsonly)
    row[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    incrementFirstOfFirst(scratch);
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

    @SideEffectsOnly("#1")
    Link(Link p, int unused) {
      this.next = p;
      // :: error: (purity.incorrect.sideeffectsonly)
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
}
