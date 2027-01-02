import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A call that side-effects only a fresh array that can hold no existing mutable object reaches no
// existing object, so it cannot change an operand of the comparison that contains it.  A fresh
// array that can hold a mutable object might acquire one during the call, even if it initially
// holds none.
public class SideEffectsOnlyFreshArrayInComparison {

  static class Holder {
    @Nullable Object item;
  }

  @SideEffectsOnly("#1")
  static Object touch(Object array, Object witness) {
    return witness;
  }

  // Stores `h` in the fresh array and then clears `h.item` through the array.  Both writes are
  // rooted at `slots`, which the annotation permits.
  @SideEffectsOnly("#1")
  static Object clear(Holder[] slots, Holder h, Object witness) {
    slots[0] = h;
    slots[0].item = null;
    return witness;
  }

  void freshEmptyArray(Holder h, Object witness) {
    if (h.item == touch(new Object[0], witness)) {
      h.item.toString();
    }
  }

  void freshEmptyArrayWithInitializerList(Holder h, Object witness) {
    if (h.item == touch(new Object[] {}, witness)) {
      h.item.toString();
    }
  }

  // The elements of a primitive array cannot refer to `h`.
  void freshPrimitiveArray(Holder h, Object witness) {
    if (h.item == touch(new int[3], witness)) {
      h.item.toString();
    }
  }

  // The call might store an existing object, such as `h`, in a row of the array, and then modify
  // it.
  void freshArrayWithoutInitializers(Holder h, Object witness) {
    // :: error: [new.array]
    if (h.item == touch(new @Nullable Object[2][3], witness)) {
      // :: error: (dereference.of.nullable)
      h.item.toString();
    }
  }

  // The call might store an existing object, such as `h`, in the array, and then modify it.
  void freshArrayWithNullInitializer(Holder h, Object witness) {
    if (h.item == touch(new @Nullable Object[] {null}, witness)) {
      // :: error: (dereference.of.nullable)
      h.item.toString();
    }
  }

  // `clear` stores `h` in the array and sets `h.item` to null.
  void freshArrayThatAcquiresOperand(Holder h, Object witness) {
    // :: error: [new.array]
    if (h.item == clear(new Holder[1], h, witness)) {
      // :: error: (dereference.of.nullable)
      h.item.toString();
    }
  }

  // The call might reach `h` through the array, and set `h.item` to null.
  void freshArrayWithAliasInitializer(Holder h, Object witness) {
    if (h.item == touch(new Object[] {h}, witness)) {
      // :: error: (dereference.of.nullable)
      h.item.toString();
    }
  }
}
