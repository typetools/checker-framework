import org.checkerframework.checker.nullness.qual.Nullable;

// Unboxing a reference cast refines the operand of the cast.  An explicit call to the unboxing
// method does the same.
public class UnboxingRefinesCast {
  static class Holder {
    @Nullable Boolean flag;
  }

  // Unboxing a reference cast refines the cast's operand.
  void castCondition(@Nullable Boolean b) {
    // :: error: [condition.nullable]
    if ((Boolean) b) {
      b.toString();
    }
  }

  void castReceiver(@Nullable Object o) {
    // :: error: [dereference.of.nullable]
    ((Boolean) o).booleanValue();
    o.toString();
  }

  void castOfField(Holder p) {
    // :: error: [dereference.of.nullable]
    ((Boolean) p.flag).booleanValue();
    p.flag.toString();
  }

  static class HolderHolder {
    Holder holder = new Holder();
  }

  void castOfNestedField(HolderHolder hh) {
    // :: error: [condition.nullable]
    if ((Boolean) hh.holder.flag) {
      hh.holder.flag.toString();
    }
  }

  void castOfFieldOfReassignedVariable(Holder p, Holder q) {
    // :: error: [dereference.of.nullable]
    ((Boolean) p.flag).booleanValue();
    p = q;
    // :: error: [dereference.of.nullable]
    p.flag.toString();
  }

  Holder getHolder() {
    return new Holder();
  }

  // Each call to `getHolder()` might return a different object, so unboxing does not refine
  // `getHolder().flag`.
  void castOfFieldOfMethodCall() {
    // :: error: [dereference.of.nullable]
    ((Boolean) getHolder().flag).booleanValue();
    // :: error: [dereference.of.nullable]
    getHolder().flag.toString();
  }

  static class ArrayHolder {
    static final int ZERO = 0;
    @Nullable Boolean[] values = new @Nullable Boolean[1];
  }

  // After `h = other`, `h.values[ArrayHolder.ZERO]` denotes an element of `other.values`, not the
  // element that was unboxed, so unboxing does not refine it.
  @SuppressWarnings("static") // access a static field through an instance
  void castOfUnstableOperand(ArrayHolder h, ArrayHolder other) {
    // :: error: [dereference.of.nullable]
    ((Boolean) h.values[(h = other).ZERO]).booleanValue();
    // :: error: [dereference.of.nullable]
    h.values[ArrayHolder.ZERO].booleanValue();
  }

  // Java evaluates each argument of a call before it checks that the receiver is non-null.  The
  // checker nonetheless refines the receiver before it analyzes the arguments, so it does not issue
  // an error for `o.hashCode()`.  The checker treats a receiver that is a variable in the same way.
  void castReceiverWithArgument(@Nullable Object o) {
    // :: error: [dereference.of.nullable]
    ((Boolean) o).equals(o.hashCode());
  }
}
