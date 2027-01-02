import org.checkerframework.checker.nullness.qual.Nullable;

// Unboxing the value of an assignment, or of a reference cast of an assignment, refines the target
// of the assignment.  An explicit call to the unboxing method does the same.  See also
// UnboxingRefinesCast.java.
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

  // The outer assignment does not refine the right-hand side of the inner one, which the outer
  // assignment might change, as in `x = x.next`.
  void nestedAssignmentRightHandSide(@Nullable Boolean b, @Nullable Boolean c, Holder h) {
    // :: error: [dereference.of.nullable]
    (b = (c = h.source)).booleanValue();
    // :: error: [dereference.of.nullable]
    h.source.toString();
  }

  static class Lazy {
    static @Nullable Boolean value;
  }

  static class Inner {
    static @Nullable Boolean value;
  }

  // The outer assignment might initialize class Lazy, whose initializer might write `Inner.value`,
  // so the outer assignment does not refine `Inner.value`.  It does refine the local variable `b`.
  void nestedAssignmentAfterStaticField(@Nullable Boolean b, @Nullable Boolean other) {
    // :: error: [condition.nullable]
    if (Lazy.value = (b = (Inner.value = other))) {
      // :: error: [dereference.of.nullable]
      Inner.value.toString();
      b.toString();
      Lazy.value.toString();
    }
  }

  // Unboxing a reference cast of an assignment refines the assignment's target.
  void castOfAssignment(@Nullable Boolean b, @Nullable Boolean other) {
    // :: error: [condition.nullable]
    if ((Boolean) (b = other)) {
      b.toString();
    }
  }

  // Java evaluates the arguments of a call before it checks that the receiver is non-null, so the
  // argument does not see a refinement of the receiver's assignment target.
  void assignmentReceiverWithArgument(@Nullable Boolean a, @Nullable Boolean x) {
    // :: error: [dereference.of.nullable]
    (a = x)
        .equals(
            // :: error: [dereference.of.nullable]
            a.hashCode());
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
