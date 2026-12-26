import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// After a call completes normally, a @MonotonicNonNull receiver or argument remains non-null even
// though the called method has side effects, because no code can make the field null again.
public class MonotonicNonNullReceiverRefinement {

  @MonotonicNonNull MonotonicNonNullReceiverRefinement mnn;

  @Nullable MonotonicNonNullReceiverRefinement nble;

  @SideEffectFree
  MonotonicNonNullReceiverRefinement() {}

  void act() {}

  void take(Object o) {}

  void monotonicReceiver() {
    // :: error: (dereference.of.nullable)
    mnn.act();
    mnn.act();
  }

  void monotonicReceiverOfOtherObject(MonotonicNonNullReceiverRefinement other) {
    // :: error: (dereference.of.nullable)
    other.mnn.act();
    other.mnn.act();
  }

  void monotonicArgument() {
    // :: error: (argument)
    take(mnn);
    mnn.act();
  }

  // A side-effecting call can set an ordinary field to null.
  void nullableReceiver() {
    // :: error: (dereference.of.nullable)
    nble.act();
    // :: error: (dereference.of.nullable)
    nble.act();
  }

  int count;

  int tick() {
    return count++;
  }

  void consume(int i) {}

  // An argument with side effects cannot make the field null again.
  void monotonicReceiverEffectfulArgument() {
    // :: error: (dereference.of.nullable)
    mnn.consume(tick());
    mnn.act();
  }

  void monotonicReceiverOfOtherObjectEffectfulArgument(MonotonicNonNullReceiverRefinement other) {
    // :: error: (dereference.of.nullable)
    other.mnn.consume(tick());
    other.mnn.act();
  }

  // An argument that reassigns the receiver of the field access makes the expression denote a
  // different, possibly null, field.
  void monotonicReceiverOfReassignedObject(
      MonotonicNonNullReceiverRefinement other, MonotonicNonNullReceiverRefinement replacement) {
    // :: error: (dereference.of.nullable)
    other.mnn.take(other = replacement);
    // :: error: (dereference.of.nullable)
    other.mnn.act();
  }

  MonotonicNonNullReceiverRefinement nn = new MonotonicNonNullReceiverRefinement();

  // The call might reassign the receiver of the field access, so that the expression denotes a
  // different, possibly null, field.
  void unstableReceiver() {
    // :: error: (dereference.of.nullable)
    nn.mnn.act();
    // :: error: (dereference.of.nullable)
    nn.mnn.act();
  }

  void reassignNn() {
    nn = new MonotonicNonNullReceiverRefinement();
  }

  // The call might reassign the receiver of the field access, so the explicit test no longer
  // applies.
  void unstableReceiverExplicitTest() {
    if (nn.mnn != null) {
      reassignNn();
      // :: error: (dereference.of.nullable)
      nn.mnn.act();
    }
  }

  // The call cannot reassign `other`, so the explicit test still applies.
  void stableReceiverExplicitTest(MonotonicNonNullReceiverRefinement other) {
    if (other.mnn != null) {
      reassignNn();
      other.mnn.act();
    }
  }

  @SideEffectsOnly("this.nn.mnn")
  void setNnMnn() {
    nn.mnn = new MonotonicNonNullReceiverRefinement();
  }

  @SideEffectsOnly("this.nn")
  void setNn() {
    nn = new MonotonicNonNullReceiverRefinement();
  }

  // The call can change only the monotonic field, not its receiver, so the explicit test still
  // applies.
  void sideEffectsOnlyMonotonicField() {
    if (nn.mnn != null) {
      setNnMnn();
      nn.mnn.act();
    }
  }

  // The call can reassign the receiver of the field access, so the explicit test no longer applies.
  void sideEffectsOnlyReceiver() {
    if (nn.mnn != null) {
      setNn();
      // :: error: (dereference.of.nullable)
      nn.mnn.act();
    }
  }

  static MonotonicNonNullReceiverRefinement slot = new MonotonicNonNullReceiverRefinement();

  @Pure
  static MonotonicNonNullReceiverRefinement current() {
    return slot;
  }

  @SideEffectsOnly("MonotonicNonNullReceiverRefinement.slot")
  static void replaceSlot() {
    slot = new MonotonicNonNullReceiverRefinement();
  }

  // The call can change the static field that the receiver of the field access reads, so the
  // explicit test no longer applies.
  void sideEffectsOnlyStaticFieldReadByReceiver() {
    if (current().mnn != null) {
      replaceSlot();
      // :: error: (dereference.of.nullable)
      current().mnn.act();
    }
  }

  static @MonotonicNonNull MonotonicNonNullReceiverRefinement staticMnn;

  static @Nullable MonotonicNonNullReceiverRefinement staticNble;

  @SideEffectsOnly("MonotonicNonNullReceiverRefinement.staticMnn")
  void replaceStaticMnn() {
    staticMnn = new MonotonicNonNullReceiverRefinement();
  }

  @SideEffectsOnly("MonotonicNonNullReceiverRefinement.staticNble")
  void clearStaticNble() {
    staticNble = null;
  }

  // The call can replace the static monotonic field, but it cannot make the field null.
  void sideEffectsOnlyStaticMonotonicReceiver() {
    // :: error: (dereference.of.nullable)
    staticMnn.replaceStaticMnn();
    staticMnn.act();
  }

  // The call can make the static field null.
  void sideEffectsOnlyStaticNullableReceiver() {
    // :: error: (dereference.of.nullable)
    staticNble.clearStaticNble();
    // :: error: (dereference.of.nullable)
    staticNble.act();
  }
}
