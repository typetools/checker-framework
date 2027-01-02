// The Nullness Checker accepts a contract about a field of a method call's result, such as
// `get().content`, when the store has refined that field.

import org.checkerframework.checker.nullness.qual.EnsuresNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.RequiresNonNull;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.framework.qual.RequiresQualifier;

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

  // Reassigning `box` changes the result of `get()`, so the refinement of `get().content` does not
  // hold at exit.
  @EnsuresNonNull("get().content")
  // :: error: (contracts.postcondition)
  void initThenReassignBox() {
    get().content = new Object();
    box = new Box();
  }

  // The receiver `box` is a field access.
  @EnsuresNonNull("box.content")
  void initFieldReceiver() {
    box.content = new Object();
  }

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

  void reassignsBoxBeforeCall() {
    get().content = new Object();
    box = new Box();
    // :: error: (contracts.precondition)
    requiresContent();
  }

  @RequiresNonNull("box.content")
  void requiresFieldReceiverContent() {}

  void satisfiesFieldReceiverPrecondition() {
    box.content = new Object();
    requiresFieldReceiverContent();
  }

  static class Holder {
    Box box = new Box();
  }

  Holder holder = new Holder();

  @Pure
  Holder getHolder() {
    return holder;
  }

  // The store has no value for the receiver `getHolder().box`, which is neither a local variable
  // nor a method call.
  @EnsuresNonNull("getHolder().box.content")
  void initHolderBox() {
    getHolder().box.content = new Object();
  }

  @RequiresNonNull("getHolder().box.content")
  void requiresHolderBoxContent() {}

  void satisfiesHolderBoxPrecondition() {
    getHolder().box.content = new Object();
    requiresHolderBoxContent();
  }

  // `getNondeterministic()` is not deterministic, so a later call can return a different box.
  Box getNondeterministic() {
    return box;
  }

  @RequiresNonNull("getNondeterministic().content")
  @EnsuresNonNull("getNondeterministic().content")
  // :: error: (contracts.postcondition)
  void nondeterministicReceiver() {}

  void callsNondeterministicReceiver() {
    getNondeterministic().content = new Object();
    // :: error: (contracts.precondition)
    nondeterministicReceiver();
  }

  // A requirement of the top qualifier holds even for a nondeterministic expression.
  @RequiresQualifier(expression = "getNondeterministic().content", qualifier = Nullable.class)
  void requiresNullableNondeterministic() {}

  void satisfiesNullableNondeterministicPrecondition() {
    requiresNullableNondeterministic();
  }

  void satisfiesNullableNondeterministicPreconditionAfterRefinement() {
    getNondeterministic().content = new Object();
    requiresNullableNondeterministic();
  }

  @Pure
  ContractOnFieldOfMethodCall self() {
    return this;
  }

  ContractOnFieldOfMethodCall choose() {
    return this;
  }

  // `self()` is deterministic, but its receiver `choose()` is not, so a later evaluation of
  // `choose().self()` can return a different object.
  @RequiresNonNull("choose().self().box.content")
  @EnsuresNonNull("choose().self().box.content")
  // :: error: (contracts.postcondition)
  void nondeterministicReceiverOfDeterministicCall() {}
}
