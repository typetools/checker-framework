import org.checkerframework.checker.nullness.qual.EnsuresNonNullIf;
import org.checkerframework.checker.nullness.qual.Nullable;

// Unboxing a Boolean condition keeps the facts that hold when the condition is true or false.
public class UnboxingKeepsConditionalRefinement {
  @EnsuresNonNullIf(expression = "#1", result = true)
  static Boolean isNN(@Nullable Object o) {
    return o != null;
  }

  @EnsuresNonNullIf(expression = "#1", result = false)
  static Boolean isNull(@Nullable Object o) {
    return o == null;
  }

  void ifThen(@Nullable Object o) {
    if (isNN(o)) {
      o.hashCode();
    }
  }

  void ifElse(@Nullable Object o) {
    if (isNull(o)) {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    } else {
      o.hashCode();
    }
  }

  void cast(@Nullable Object o) {
    if ((Boolean) (o != null)) {
      o.hashCode();
    }
  }

  // The unboxed expression has a type-variable type whose bound is Boolean.
  @SuppressWarnings("unchecked")
  <T extends Boolean> void castToTypeVariable(@Nullable Object o) {
    if ((T) isNN(o)) {
      o.hashCode();
    }
  }

  @SuppressWarnings("unchecked")
  <T extends Boolean> void castToTypeVariableElse(@Nullable Object o) {
    if ((T) isNull(o)) {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    } else {
      o.hashCode();
    }
  }

  void whileLoop(@Nullable Object o) {
    while (isNN(o)) {
      o.hashCode();
    }
  }

  void whileExit(@Nullable Object o) {
    while (isNull(o)) {}
    o.hashCode();
  }

  void doWhileExit(@Nullable Object o) {
    do {} while (isNull(o));
    o.hashCode();
  }

  void forLoop(@Nullable Object o) {
    for (; isNN(o); ) {
      o.hashCode();
    }
  }

  int ternary(@Nullable Object o) {
    return isNN(o) ? o.hashCode() : 0;
  }

  void not(@Nullable Object o) {
    if (!isNull(o)) {
      o.hashCode();
    }
  }

  // In the following, a fact that holds when isNN(o) is true does not hold when the whole
  // condition is true.

  void bitwiseOr(@Nullable Object o, Boolean c) {
    if (c | isNN(o)) {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    }
  }

  void bitwiseXor(@Nullable Object o, Boolean c) {
    if (c ^ isNN(o)) {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    }
  }

  void equalTo(@Nullable Object o, boolean b) {
    if (b == isNN(o)) {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    }
  }

  void notEqual(@Nullable Object o, Boolean b) {
    if (isNN(o) != b) {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    }
  }

  void ternaryOperand(@Nullable Object o, boolean c) {
    if (c ? isNN(o) : true) {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    }
  }

  void bitwiseAnd(@Nullable Object o, Boolean c) {
    if (c & isNN(o)) {
      o.hashCode();
    }
  }

  // The facts that hold when an operand is true or false do not necessarily hold when the
  // enclosing expression is true or false.

  void unrefinedLeftOfBitwiseOr(@Nullable Object o, Boolean b) {
    if (isNN(o) | b) {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    }
  }

  void unrefinedLeftOfXor(@Nullable Object o, Boolean b) {
    if (isNN(o) ^ b) {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    }
  }

  void unrefinedLeftOfEqualTo(@Nullable Object o, boolean x) {
    if (isNN(o) == x) {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    }
  }

  // A boxed constant, which is unboxed because the other operand is primitive.

  @EnsuresNonNullIf(expression = "#1", result = true)
  static boolean isNNPrim(@Nullable Object o) {
    return o != null;
  }

  void equalToBoxedConstant(@Nullable Object o) {
    if (isNNPrim(o) == (Boolean) true) {
      o.hashCode();
    }
  }

  void notEqualBoxedConstant(@Nullable Object o) {
    if (isNNPrim(o) != (Boolean) true) {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    } else {
      o.hashCode();
    }
  }

  void notBoxedConstant(@Nullable Object o) {
    if (isNNPrim(o) == !(Boolean) false) {
      o.hashCode();
    }
  }

  void orNegatedBoxedTrue(@Nullable Object o) {
    if (isNNPrim(o) | !(Boolean) true) {
    } else {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    }
  }

  // The CFG does not unbox an operand whose type is a type variable bounded by Boolean.
  @SuppressWarnings("unchecked")
  <T extends Boolean> void typeVariableEqualToTrue(@Nullable Object o) {
    if (((T) isNN(o)) == true) {
      o.hashCode();
    } else {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    }
  }

  @SuppressWarnings("unchecked")
  <T extends Boolean> void typeVariableNotEqualFalse(@Nullable Object o) {
    if (((T) isNN(o)) != false) {
      o.hashCode();
    }
  }

  @SuppressWarnings("unchecked")
  <T extends Boolean & java.io.Serializable> void intersectionEqualToTrue(@Nullable Object o) {
    if (((T) isNN(o)) == true) {
      o.hashCode();
    } else {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    }
  }

  // Two references are compared by reference, so equality says nothing about isNN(o).
  @SuppressWarnings("unchecked")
  <T extends Boolean> void typeVariableEqualToReference(@Nullable Object o, T t) {
    if (((T) isNN(o)) == t) {
      // :: error: [dereference.of.nullable]
      o.hashCode();
    }
  }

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
