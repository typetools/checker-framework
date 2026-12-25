import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// The receiver of a call is a method call whose result depends on a static field.  If an argument
// writes that static field, normal completion of the call does not show that the receiver
// expression is non-null afterward.  See also ReceiverReassignedInArgument.java.
public class ReceiverDependsOnStaticField {

  static @Nullable ReceiverDependsOnStaticField slot;

  @Pure
  static @Nullable ReceiverDependsOnStaticField current() {
    return slot;
  }

  @SideEffectFree
  void sefAccept(@Nullable Object o) {}

  void directAssignment() {
    if (current() == null) {
      return;
    }
    current().sefAccept(slot = null);
    // :: error: (dereference.of.nullable)
    current().toString();
  }

  void clearSlot() {
    slot = null;
  }

  void acceptNonNull(Object o) {}

  // The invoked method is not side-effect-free and might write the static field, so normal
  // completion of the call does not show that the receiver is non-null afterward.
  // These tests do not first test `current()` against null:  the store retains a refinement of a
  // static call with no modifiable argument, such as `current()`, across a call that is not
  // side-effect-free (see sideeffectsonly/StaticPureCallRefinement.java).
  void sideEffectingCallNoArguments() {
    // :: error: (dereference.of.nullable)
    current().clearSlot();
    // :: error: (dereference.of.nullable)
    current().toString();
  }

  void clearSlotAndThrow() throws IOException {
    slot = null;
    throw new IOException();
  }

  // Likewise on the exceptional path:  the invoked method might write the static field before it
  // throws.  The handler catches only the checked exception that the invoked method throws, not the
  // NullPointerException for a null receiver, so every store that reaches the handler is one in
  // which the method ran.
  void sideEffectingCallHandler() {
    try {
      // :: error: (dereference.of.nullable)
      current().clearSlotAndThrow();
    } catch (IOException e) {
      // :: error: (dereference.of.nullable)
      current().toString();
    }
  }

  // Likewise for an argument passed to a non-null parameter.
  void sideEffectingCallNonNullArgument() {
    // :: error: (argument)
    acceptNonNull(current());
    // :: error: (dereference.of.nullable)
    current().toString();
  }

  @Pure
  @Nullable ReceiverDependsOnStaticField instanceCurrent() {
    return slot;
  }

  @SideEffectsOnly("ReceiverDependsOnStaticField.slot")
  void clearSlotOnly() {
    slot = null;
  }

  // The invoked method writes only the static field, which is not reachable from the receiver and
  // arguments of `instanceCurrent()`.  But `instanceCurrent()` reads the static field, so normal
  // completion of the call does not show that the receiver is non-null afterward.
  void sideEffectsOnlyStaticField() {
    // :: error: (dereference.of.nullable)
    instanceCurrent().clearSlotOnly();
    // :: error: (dereference.of.nullable)
    instanceCurrent().toString();
  }

  @SideEffectsOnly("ReceiverDependsOnStaticField.slot")
  static int clearSlotAndReturn() {
    slot = null;
    return 0;
  }

  // An argument writes only the static field, which `current()` does not contain.  But
  // `current()` reads the static field, so normal completion of the side-effect-free call does
  // not show that the receiver is non-null afterward.
  void sideEffectsOnlyStaticFieldInArgument() {
    // :: error: (dereference.of.nullable)
    current().sefAccept(clearSlotAndReturn());
    // :: error: (dereference.of.nullable)
    current().toString();
  }
}
