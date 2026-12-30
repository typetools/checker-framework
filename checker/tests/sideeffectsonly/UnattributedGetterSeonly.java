// The checker examines the body of a getter that a later top-level class in the same file declares.
// javac might not yet have attributed that class, so its body has no symbols or types.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class UnattributedGetterSeonly {

  static final UnattributedNode SHARED = new UnattributedNode();

  @SideEffectsOnly({"#1.next", "#1.getNext()"})
  static void reassignThenWriteThroughGetter(UnattributedHolder h) {
    h.next = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.getNext().value++;
  }

  @SideEffectsOnly({"#1.marker", "#1.items[#1.slot()]"})
  static void assignNullThenAssignConstantSlot(UnattributedHolder h) {
    h.marker = null;
    h.items[h.slot()] = null;
  }

  // `C.this`, within a method of `C`, is the method's receiver.
  @SideEffectsOnly({"#1.marker", "#1.items[#1.qualifiedThisSlot()]"})
  static void assignNullThenAssignQualifiedThisSlot(UnattributedHolder h) {
    h.marker = null;
    h.items[h.qualifiedThisSlot()] = null;
  }

  @SideEffectsOnly({"#1.marker", "#1.items[#1.tableSlot()]"})
  static void assignNullThenAssignChainSlot(UnattributedHolder h) {
    h.marker = null;
    h.items[h.tableSlot()] = null;
  }

  @SideEffectsOnly({"#1.table", "#1.items[#1.tableSlot()]"})
  static void reassignTableThenAssignChainSlot(UnattributedHolder h, UnattributedTable t) {
    h.table = t;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.items[h.tableSlot()] = null;
  }

  // The getter returns `h.items[0].next`, which does not depend on `h.index`.
  @SideEffectsOnly("#1")
  static void writeThenWriteThroughElementGetter(UnattributedHolder h) {
    h.index++;
    h.getItemNext().value++;
  }

  @SideEffectsOnly("#1")
  static void reassignElementThenWriteThroughElementGetter(UnattributedHolder h) {
    h.items[0] = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.getItemNext().value++;
  }

  // The getter returns `h.item.next`, where `item` is inherited from a generic superclass.
  @SideEffectsOnly("#1")
  static void writeThenWriteThroughInheritedGenericGetter(UnattributedGenericChild h) {
    h.value++;
    h.getItemNext().value++;
  }

  @SideEffectsOnly("#1")
  static void reassignThenWriteThroughInheritedGenericGetter(UnattributedGenericChild h) {
    h.item = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.getItemNext().value++;
  }

  // The getter returns `h.box.item.next`.
  @SideEffectsOnly("#1")
  static void writeThenWriteThroughGenericFieldGetter(UnattributedGenericChild h) {
    h.value++;
    h.getBoxItemNext().value++;
  }

  @SideEffectsOnly("#1")
  static void reassignThenWriteThroughGenericFieldGetter(
      UnattributedGenericChild h, UnattributedGeneric<UnattributedNode> other) {
    h.box = other;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.getBoxItemNext().value++;
  }

  // The getter returns `h.item.next`, where the type of `item` is a type variable.  Neither write
  // changes `h.item` or `h.item.next`.
  @SideEffectsOnly("#1")
  static void writeThenWriteThroughTypeVariableGetter(UnattributedBounded<UnattributedNode> h) {
    h.other = SHARED;
    h.getItemNext().value++;
  }

  @SideEffectsOnly("#1")
  static void reassignThenWriteThroughTypeVariableGetter(UnattributedBounded<UnattributedNode> h) {
    h.item = SHARED;
    // :: error: (purity.incorrect.sideeffectsonly)
    h.getItemNext().value++;
  }
}

class UnattributedNode {
  int value;
  UnattributedNode next;
}

final class UnattributedHolder {
  UnattributedNode next;
  UnattributedNode marker;
  UnattributedNode[] items;
  int index;
  UnattributedTable table;

  @Pure
  UnattributedNode getNext() {
    return this.next;
  }

  @Pure
  int slot() {
    return 0;
  }

  @Pure
  int qualifiedThisSlot() {
    return UnattributedHolder.this.index;
  }

  @Pure
  int tableSlot() {
    return this.table.index;
  }

  @Pure
  UnattributedNode getItemNext() {
    return items[0].next;
  }
}

class UnattributedTable {
  int index;
}

class UnattributedGeneric<T> {
  T item;
}

final class UnattributedBounded<T extends UnattributedNode> {
  T item;
  UnattributedNode other;

  @Pure
  UnattributedNode getItemNext() {
    return item.next;
  }
}

final class UnattributedGenericChild extends UnattributedGeneric<UnattributedNode> {
  int value;
  UnattributedGeneric<UnattributedNode> box;

  @Pure
  UnattributedNode getItemNext() {
    return item.next;
  }

  @Pure
  UnattributedNode getBoxItemNext() {
    return box.item.next;
  }
}
