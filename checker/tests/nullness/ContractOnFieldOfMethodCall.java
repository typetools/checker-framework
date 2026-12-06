// A contract about a field of a method call's result, such as `get().content`, is satisfied by a
// refinement of that field.

import org.checkerframework.checker.nullness.qual.EnsuresNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.RequiresNonNull;
import org.checkerframework.dataflow.qual.Pure;

public class ContractOnFieldOfMethodCall {

  static class Box {
    @Nullable Object content;
  }

  Box box = new Box();

  @Pure
  Box get() {
    return box;
  }

  @EnsuresNonNull("get().content")
  void init() {
    get().content = new Object();
  }

  @EnsuresNonNull("get().content")
  // :: error: (contracts.postcondition)
  void doesNotInit() {}

  @RequiresNonNull("get().content")
  void requiresContent() {}

  void satisfiesPrecondition() {
    get().content = new Object();
    requiresContent();
  }

  void doesNotSatisfyPrecondition() {
    // :: error: (contracts.precondition)
    requiresContent();
  }
}
