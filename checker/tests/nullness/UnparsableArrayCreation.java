// An array creation expression that the Checker Framework cannot parse leads to an error, not a
// crash.

import org.checkerframework.checker.nullness.qual.*;
import org.checkerframework.dataflow.qual.Pure;

public class UnparsableArrayCreation {

  @Pure
  @Nullable Object find(Object[] a) {
    return null;
  }

  @RequiresNonNull("find(new Unknown[0])")
  // :: error: [flowexpr.parse.error.contract]
  void unknownElementType() {}

  @RequiresNonNull("find(new Unknown[][] {})")
  // :: error: [flowexpr.parse.error.contract]
  void unknownNestedElementType() {}

  @RequiresNonNull("find(new java.util.Unknown[0])")
  // :: error: [flowexpr.parse.error.contract]
  void unknownQualifiedElementType() {}

  @RequiresNonNull("find(new int[][] {{1}})")
  // :: error: [flowexpr.parse.error.contract]
  void nestedInitializer() {}

  @RequiresNonNull("find(new String[] {\"a\"})")
  void initializer() {}

  @RequiresNonNull("find(new int[1][])")
  void dimension() {}
}
