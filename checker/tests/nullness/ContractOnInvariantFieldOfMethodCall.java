// The Nullness Checker uses the declared return type of a method to determine whether the method's
// result is initialized, and therefore whether a `@NonNull` field of the result is non-null.

import org.checkerframework.checker.initialization.qual.UnknownInitialization;
import org.checkerframework.checker.nullness.qual.EnsuresNonNull;
import org.checkerframework.checker.nullness.qual.RequiresNonNull;
import org.checkerframework.dataflow.qual.Pure;

public class ContractOnInvariantFieldOfMethodCall {

  static class Box {
    Object nn = new Object();
  }

  Box box = new Box();

  @Pure
  Box get() {
    return box;
  }

  @Pure
  @UnknownInitialization Box getUnknownInitialization() {
    return box;
  }

  @EnsuresNonNull("get().nn")
  void ensuresInvariantField() {}

  @RequiresNonNull("get().nn")
  void requiresInvariantField() {}

  void satisfiesPrecondition() {
    requiresInvariantField();
  }

  // The precondition puts `get()` in the store.  The store's value for `get()` does not show that
  // the result is initialized, but the declared return type of `get()` does.
  @RequiresNonNull("get()")
  @EnsuresNonNull("get().nn")
  void ensuresInvariantFieldWhenStoreHasReceiver() {}

  @EnsuresNonNull("get()")
  void ensuresReceiver() {
    get().toString();
  }

  void satisfiesPreconditionWhenStoreHasReceiver() {
    ensuresReceiver();
    requiresInvariantField();
  }

  // The result of `getUnknownInitialization()` might be under initialization, so its field `nn`
  // might be null.
  @EnsuresNonNull("getUnknownInitialization().nn")
  // :: error: (contracts.postcondition)
  void ensuresFieldOfUnknownInitialization() {}

  @RequiresNonNull("getUnknownInitialization().nn")
  void requiresFieldOfUnknownInitialization() {}

  void doesNotSatisfyPrecondition() {
    // :: error: (contracts.precondition)
    requiresFieldOfUnknownInitialization();
  }
}
