import org.checkerframework.checker.nullness.qual.Nullable;

// Unboxing the value of an assignment refines the target of the assignment, and unboxing a
// reference cast refines the operand of the cast.  An explicit call to the unboxing method does the
// same.
public class UnboxingRefinesAssignmentAndCast {
  // Unboxing an assignment refines the assignment's target.
  void assignmentCondition(@Nullable Boolean b, @Nullable Boolean other) {
    // :: error: [condition.nullable]
    if (b = other) {
      b.toString();
    }
  }

  @Nullable Boolean field;

  void assignmentToFieldOfThis(@Nullable Boolean other) {
    // :: error: [condition.nullable]
    if (this.field = other) {
      this.field.toString();
    }
  }

  static class Holder {
    @Nullable Boolean flag;
    @Nullable Boolean source;
  }

  // The assignment writes the field of the original `p`, not of `q`, so it does not refine
  // `p.flag`.
  void assignmentToFieldOfReassignedReceiver(Holder p, Holder q) {
    // :: error: [condition.nullable]
    if (p.flag = (p = q).source) {
      // :: error: [dereference.of.nullable]
      p.flag.toString();
    }
  }

  // Unboxing a nested assignment refines each target.
  void nestedAssignmentCondition(
      @Nullable Boolean b, @Nullable Boolean c, @Nullable Boolean other) {
    // :: error: [condition.nullable]
    if (b = (c = other)) {
      b.toString();
      c.toString();
    }
  }

  void nestedAssignmentReceiver(@Nullable Boolean b, @Nullable Boolean c, @Nullable Boolean other) {
    // :: error: [dereference.of.nullable]
    (b = (c = other)).booleanValue();
    b.toString();
    c.toString();
  }

  // Unboxing a nested assignment also refines the right-hand side of the inner assignment, because
  // writing `b` and `c` does not change `h.source`.
  void nestedAssignmentRightHandSide(@Nullable Boolean b, @Nullable Boolean c, Holder h) {
    // :: error: [dereference.of.nullable]
    (b = (c = h.source)).booleanValue();
    h.source.toString();
  }

  static class Lazy {
    static @Nullable Boolean value;
  }

  static class Inner {
    static @Nullable Boolean value;
  }

  // The outer assignment might initialize class Lazy, whose initializer might write `Inner.value`.
  // The analysis does not account for the writes of a static initializer, so unboxing refines
  // `Inner.value` even though `Inner.value` might be null.
  void nestedAssignmentAfterStaticField(@Nullable Boolean b, @Nullable Boolean other) {
    // :: error: [condition.nullable]
    if (Lazy.value = (b = (Inner.value = other))) {
      Inner.value.toString();
      b.toString();
      Lazy.value.toString();
    }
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

  void castOfAssignment(@Nullable Boolean b, @Nullable Boolean other) {
    // :: error: [condition.nullable]
    if ((Boolean) (b = other)) {
      b.toString();
    }
  }

  // Java evaluates each argument of a call before it checks that the receiver is non-null.  The
  // checker nonetheless refines the receiver before it analyzes the arguments, so it does not issue
  // an error for `a.hashCode()`.  The checker treats a receiver that is a variable in the same way.
  void assignmentReceiverWithArgument(@Nullable Boolean a, @Nullable Boolean x) {
    // :: error: [dereference.of.nullable]
    (a = x).equals(a.hashCode());
  }

  static class Sub extends Holder {
    void assignmentToFieldOfSuper(@Nullable Boolean other) {
      // :: error: [condition.nullable]
      if (super.flag = other) {
        super.flag.toString();
      }
    }
  }
}
