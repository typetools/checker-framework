import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A call keeps the refinement of a field that has a monotonic qualifier only if the call cannot
// change the receiver of the field access.  If the call changes the receiver, then the field access
// denotes a field of a different object, and that field might be null.
public class MonotonicNonNullReceiverMayChange {

  @MonotonicNonNull MonotonicNonNullReceiverMayChange mnn;

  @Nullable MonotonicNonNullReceiverMayChange nble;

  MonotonicNonNullReceiverMayChange nn = new MonotonicNonNullReceiverMayChange();

  @SideEffectFree
  MonotonicNonNullReceiverMayChange() {}

  void act() {}

  void reassignNn() {
    nn = new MonotonicNonNullReceiverMayChange();
  }

  // The call might reassign the receiver of the field access, so the explicit test no longer
  // applies.
  void unstableReceiverExplicitTest() {
    if (nn.mnn != null) {
      reassignNn();
      // :: error: (dereference.of.nullable)
      nn.mnn.act();
    }
  }

  // The call cannot reassign `other`, so the explicit test still applies.
  void stableReceiverExplicitTest(MonotonicNonNullReceiverMayChange other) {
    if (other.mnn != null) {
      reassignNn();
      other.mnn.act();
    }
  }

  @SideEffectsOnly("this.nn.mnn")
  void setNnMnn() {
    nn.mnn = new MonotonicNonNullReceiverMayChange();
  }

  @SideEffectsOnly("this.nn")
  void setNn() {
    nn = new MonotonicNonNullReceiverMayChange();
  }

  // The call can change only the monotonic field, not its receiver, so the explicit test still
  // applies.
  void sideEffectsOnlyMonotonicField() {
    if (nn.mnn != null) {
      setNnMnn();
      nn.mnn.act();
    }
  }

  // The call can reassign the receiver of the field access, so the explicit test no longer applies.
  void sideEffectsOnlyReceiver() {
    if (nn.mnn != null) {
      setNn();
      // :: error: (dereference.of.nullable)
      nn.mnn.act();
    }
  }

  static MonotonicNonNullReceiverMayChange slot = new MonotonicNonNullReceiverMayChange();

  @Pure
  static MonotonicNonNullReceiverMayChange current() {
    return slot;
  }

  @SideEffectsOnly("MonotonicNonNullReceiverMayChange.slot")
  static void replaceSlot() {
    slot = new MonotonicNonNullReceiverMayChange();
  }

  // The call can change the static field that the receiver of the field access reads, so the
  // explicit test no longer applies.
  void sideEffectsOnlyStaticFieldReadByReceiver() {
    if (current().mnn != null) {
      replaceSlot();
      // :: error: (dereference.of.nullable)
      current().mnn.act();
    }
  }

  static class Holder {
    static MonotonicNonNullReceiverMayChange held = new MonotonicNonNullReceiverMayChange();
  }

  @Pure
  static MonotonicNonNullReceiverMayChange currentHeld() {
    return Holder.held;
  }

  @SideEffectsOnly("Holder.held")
  static void replaceHeld() {
    Holder.held = new MonotonicNonNullReceiverMayChange();
  }

  // The call can change a static field, of another class, that the receiver of the field access
  // reads.  The explicit test no longer applies, even though the field is not monotonic.
  void sideEffectsOnlyStaticFieldOfOtherClassReadByReceiver() {
    if (currentHeld().nble != null) {
      replaceHeld();
      // :: error: (dereference.of.nullable)
      currentHeld().nble.act();
    }
  }

  static class ArrayHolder {
    static MonotonicNonNullReceiverMayChange[] arr = {new MonotonicNonNullReceiverMayChange()};
  }

  static class ArrayHolderA extends ArrayHolder {}

  static class ArrayHolderB extends ArrayHolder {}

  @SideEffectsOnly("ArrayHolderB.arr[0]")
  static void replaceElement() {
    ArrayHolderB.arr[0] = new MonotonicNonNullReceiverMayChange();
  }

  // The call can reassign the receiver of the field access, so the explicit test no longer applies.
  void sideEffectsOnlyArrayElementReceiver() {
    if (ArrayHolderB.arr[0].mnn != null) {
      replaceElement();
      // :: error: (dereference.of.nullable)
      ArrayHolderB.arr[0].mnn.act();
    }
  }

  // `ArrayHolderA.arr` and `ArrayHolderB.arr` are the same field, so the call can reassign the
  // receiver of the field access, and the explicit test no longer applies.
  void sideEffectsOnlyArrayElementReceiverThroughOtherQualifier() {
    if (ArrayHolderA.arr[0].mnn != null) {
      replaceElement();
      // :: error: (dereference.of.nullable)
      ArrayHolderA.arr[0].mnn.act();
    }
  }
}
