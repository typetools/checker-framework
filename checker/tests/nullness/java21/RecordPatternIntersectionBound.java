import java.io.Serializable;
import java.util.RandomAccess;
import org.checkerframework.checker.nullness.qual.Nullable;

// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// The Java type of a `var` binding variable can be an intersection type whose bounds come from both
// a wildcard bound and the declared bound of a type parameter, in either order.  The type of the
// record component can be a type variable whose Java type is a subtype of the binding variable's
// Java type only through a bound other than its leftmost one.
public class RecordPatternIntersectionBound {

  record Box<T extends @Nullable CharSequence & Serializable>(T value) {}

  record Cell<E>(E value) {}

  void explicitType(Box<? extends Comparable<String>> b) {
    if (b instanceof Box<? extends Comparable<String>>(var x)) {
      x.toString();
      int i = x.compareTo("");
    }
  }

  void inferredType(Box<? extends Comparable<String>> b) {
    if (b instanceof Box(var x)) {
      x.toString();
    }
  }

  void nullable(Box<? extends @Nullable Comparable<String>> b) {
    if (b instanceof Box(var x)) {
      // :: error: [dereference.of.nullable]
      x.toString();
    }
  }

  void randomAccess(Box<? extends RandomAccess> b) {
    if (b instanceof Box<? extends RandomAccess>(var x)) {
      x.toString();
    }
  }

  void sameBoundsOtherOrder(Box<? extends Serializable> b) {
    if (b instanceof Box<? extends Serializable>(var x)) {
      x.toString();
    }
  }

  <T extends CharSequence & Serializable> void nonLeftmostBound(Cell<T> c) {
    if (c instanceof Cell<? extends Serializable>(var x)) {
      x.toString();
      Serializable s = x;
    }
  }

  <T extends @Nullable CharSequence & @Nullable Serializable> void nonLeftmostBoundNullable(
      Cell<T> c) {
    if (c instanceof Cell<? extends Serializable>(var x)) {
      // :: error: [dereference.of.nullable]
      x.toString();
    }
  }

  record CloneableCell<E extends Cloneable>(E value) {}

  // The record component's type is an intersection that contains a type variable, and the binding
  // variable's Java type is a supertype of a non-leftmost bound of that type variable.
  <T extends CharSequence & Serializable> void typeVariableInIntersection(
      CloneableCell<? extends T> c) {
    if (c instanceof CloneableCell<? extends Serializable>(var x)) {
      x.toString();
      Serializable s = x;
    }
  }

  // The erasure of T[] is CharSequence[], which is not a subtype of Serializable[].
  <T extends CharSequence & Serializable> void nonLeftmostBoundArray(Cell<T[]> c) {
    if (c instanceof Cell<? extends Serializable[]>(var x)) {
      x[0].toString();
      Serializable[] s = x;
    }
  }

  <T extends @Nullable CharSequence & @Nullable Serializable> void nonLeftmostBoundArrayNullable(
      Cell<T[]> c) {
    if (c instanceof Cell<? extends Serializable[]>(var x)) {
      // :: error: [dereference.of.nullable]
      x[0].toString();
    }
  }

  void caseLabel(Box<? extends @Nullable Comparable<String>> b) {
    switch (b) {
      case Box(var x) -> {
        // :: error: [dereference.of.nullable]
        x.toString();
      }
      default -> {}
    }
  }
}
