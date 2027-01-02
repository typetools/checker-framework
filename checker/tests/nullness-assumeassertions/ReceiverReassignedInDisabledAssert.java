// @below-java17-jdk-skip-test

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;

// With -AassumeAssertionsAreDisabled, the CFG omits an assert statement unless its detail message
// activates it with @AssumeAssertion.  An omitted assert statement does not reassign the receiver.
public class ReceiverReassignedInDisabledAssert {

  @Nullable ReceiverReassignedInDisabledAssert f;

  @SideEffectFree
  void take(int i) {}

  void disabledAssert(int tag) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            assert (f = null) == null;
            yield 0;
          }
        });
    f.toString();
  }

  void activatedAssert(int tag) {
    // :: error: (dereference.of.nullable)
    f.take(
        switch (tag) {
          default -> {
            assert (f = null) == null : "@AssumeAssertion(nullness)";
            yield 0;
          }
        });
    // :: error: (dereference.of.nullable)
    f.toString();
  }
}
