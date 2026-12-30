// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Test that a record pattern, in an instanceof or in a case other than the last one, can throw
// MatchException.  A record pattern calls accessor methods, and the switch or instanceof wraps any
// exception that an accessor throws in a MatchException (JLS 14.30.2).

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class RecordPatternAccessorException {

  sealed interface Shape permits Circle, Square {}

  record Circle(int radius) implements Shape {
    @Override
    public int radius() {
      throw new IllegalStateException();
    }
  }

  record Square(int side) implements Shape {}

  void accessorThrows(Shape s) {
    @Nullable Object x = "";
    try {
      x = null;
      switch (s) {
        case Circle(int r) -> {}
        case Shape t -> {}
      }
      x = "";
    } catch (MatchException e) {
      // :: error: [dereference.of.nullable]
      x.hashCode();
    }
  }

  // An accessor can throw an exception even if it is side-effect-free, and even if the record
  // pattern matches every value of the selector expression.
  record Dividing(int x) {
    @SideEffectFree
    @Override
    public int x() {
      return 1 / x;
    }
  }

  void sideEffectFreeAccessorThrowsAlwaysMatches(Dividing d) {
    @Nullable Object x = "";
    try {
      x = null;
      switch (d) {
        case Dividing(int quotient) -> {}
      }
      x = "";
    } catch (MatchException e) {
      // :: error: [dereference.of.nullable]
      x.hashCode();
    }
  }

  void accessorThrowsInInstanceof(Object o) {
    @Nullable Object x = "";
    try {
      x = null;
      if (o instanceof Circle(int r)) {}
      x = "";
    } catch (MatchException e) {
      // :: error: [dereference.of.nullable]
      x.hashCode();
    }
  }

  void sideEffectFreeAccessorThrowsInInstanceof(Object o) {
    @Nullable Object x = "";
    try {
      x = null;
      if (o instanceof Dividing(int quotient)) {}
      x = "";
    } catch (MatchException e) {
      // :: error: [dereference.of.nullable]
      x.hashCode();
    }
  }

  // A type pattern calls no accessor method.
  void typePatternInInstanceof(Object o) {
    @Nullable Object x = "";
    try {
      x = null;
      if (o instanceof Circle c) {}
      x = "";
    } catch (MatchException e) {
      // The catch block is unreachable.
      x.hashCode();
    }
  }

  // A record pattern with no components calls no accessor method.
  void zeroComponentRecordPatternInInstanceof(Object o) {
    @Nullable Object x = "";
    try {
      x = null;
      if (o instanceof Empty()) {}
      x = "";
    } catch (MatchException e) {
      // The catch block is unreachable.
      x.hashCode();
    }
  }

  // A type pattern calls no accessor method.
  void typePattern(Shape s) {
    @Nullable Object x = "";
    try {
      x = null;
      switch (s) {
        case Circle c -> {}
        case Shape t -> {}
      }
      x = "";
    } catch (MatchException e) {
      // The catch block is unreachable.
      x.hashCode();
    }
  }

  record Empty() {}

  // A record pattern with no components calls no accessor method.
  void zeroComponentRecordPattern(Object o) {
    @Nullable Object x = "";
    try {
      x = null;
      switch (o) {
        case Empty() -> {}
        default -> {}
      }
      x = "";
    } catch (MatchException e) {
      // The catch block is unreachable.
      x.hashCode();
    }
  }
}
