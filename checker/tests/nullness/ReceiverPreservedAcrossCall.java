import java.io.IOException;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// After a call completes, its receiver is non-null.  If the store keeps facts about the receiver
// across the call, then the receiver remains non-null afterward, and in a handler for an exception
// that the callee throws.
public class ReceiverPreservedAcrossCall {

  @Nullable ReceiverPreservedAcrossCall f;

  @MonotonicNonNull ReceiverPreservedAcrossCall g;

  int count;

  @SideEffectsOnly("this.count")
  void tick() throws IOException {
    count++;
  }

  void act() {}

  // tick() does not change f.
  void sideEffectsOnly() throws IOException {
    // :: error: (dereference.of.nullable)
    f.tick();
    f.tick();
  }

  void sideEffectsOnlyException() {
    try {
      // :: error: (dereference.of.nullable)
      f.tick();
    } catch (IOException e) {
      f.toString();
    }
  }

  // A @MonotonicNonNull field remains non-null.
  void monotonic() {
    // :: error: (dereference.of.nullable)
    g.act();
    g.act();
  }

  // act() might set f to null.
  void unannotated() {
    // :: error: (dereference.of.nullable)
    f.act();
    // :: error: (dereference.of.nullable)
    f.act();
  }
}
