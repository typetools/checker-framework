import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A method of an inner class whose @SideEffectsOnly annotation names a field of the enclosing
// instance, such as `ReceiverReassignedByEnclosingInstanceEffect.this.f`, may modify that field.
// Viewpoint adaptation to a call `resource.clearAndReturn()` would replace the enclosing instance
// by `resource`, which is not that instance.
public class ReceiverReassignedByEnclosingInstanceEffect {

  // Box is final and has no fields, so nothing is reachable from a Box.
  static final class Box {
    @SideEffectFree
    void take(int i) {}
  }

  @Nullable Box f;

  class OuterClearingResource {
    @SideEffectsOnly("ReceiverReassignedByEnclosingInstanceEffect.this.f")
    int clearAndReturn() {
      f = null;
      return 0;
    }
  }

  // The argument modifies the enclosing instance's f, which is this.f.
  void argumentClearsEnclosingInstanceField(OuterClearingResource resource) {
    // :: error: (dereference.of.nullable)
    f.take(resource.clearAndReturn());
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  class OtherState {
    int count;

    @SideEffectsOnly("this.count")
    int bump() {
      return count++;
    }
  }

  // The argument modifies only other.count, which cannot reassign f.
  void argumentModifiesOtherState(OtherState other) {
    // :: error: (dereference.of.nullable)
    f.take(other.bump());
    f.toString();
  }
}
