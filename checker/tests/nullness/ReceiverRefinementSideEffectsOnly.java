import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// After a call completes normally, its receiver is non-null, unless the call might have made the
// receiver expression null.  A @SideEffectsOnly annotation limits what the call might change.
public class ReceiverRefinementSideEffectsOnly {

  static class Counter {
    int count;

    @SideEffectsOnly("this.count")
    void bump() {
      count++;
    }

    @SideEffectsOnly("#1.f")
    void clear(ReceiverRefinementSideEffectsOnly holder) {
      holder.f = null;
    }

    void unannotated() {}

    @SideEffectFree
    void sefAccept(int i) {}
  }

  @Nullable Counter f;

  void sideEffectsOnlyOtherState() {
    // :: error: (dereference.of.nullable)
    f.bump();
    f.toString();
  }

  void sideEffectsOnlyReceiverHolder() {
    // :: error: (dereference.of.nullable)
    f.clear(this);
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  void arbitrarySideEffects() {
    // :: error: (dereference.of.nullable)
    f.unannotated();
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  // An argument that invokes a @SideEffectsOnly method.

  static int ticks;

  @SideEffectsOnly("ReceiverRefinementSideEffectsOnly.ticks")
  static int tick() {
    return ticks++;
  }

  @SideEffectsOnly("this.f")
  int clearF() {
    f = null;
    return 0;
  }

  int unannotatedInt() {
    return 0;
  }

  void sideEffectsOnlyArgumentOtherState() {
    // :: error: (dereference.of.nullable)
    f.sefAccept(tick());
    f.toString();
  }

  void sideEffectsOnlyArgumentReceiver() {
    // :: error: (dereference.of.nullable)
    f.sefAccept(clearF());
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  void arbitrarySideEffectsArgument() {
    // :: error: (dereference.of.nullable)
    f.sefAccept(unannotatedInt());
    // :: error: (dereference.of.nullable)
    f.toString();
  }
}
