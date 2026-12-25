import java.io.IOException;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// After a call completes normally, its receiver is non-null, unless the call might have made the
// receiver expression null.  A @SideEffectsOnly annotation limits what the call might change.
public class ReceiverRefinementSideEffectsOnly {

  // Counter is final and has only a scalar field, so no other object is reachable from a Counter.
  static final class Counter {
    int count;

    @SideEffectsOnly("this.count")
    void bump() {
      count++;
    }

    @SideEffectsOnly("#1.f")
    void clear(ReceiverRefinementSideEffectsOnly holder) {
      holder.f = null;
    }

    @SideEffectsOnly("this.count")
    void bumpOrThrow() throws IOException {
      count++;
      if (count > 10) {
        throw new IOException();
      }
    }

    @SideEffectsOnly("this.count")
    int bumpAndGet() {
      return ++count;
    }

    @SideEffectsOnly("this.count")
    void bumpIf(boolean b) {
      if (b) {
        count++;
      }
    }

    void unannotated() {}

    void unannotatedOrThrow() throws IOException {}

    @SideEffectsOnly("#1[0]")
    void clearElement0OrThrow(@Nullable Counter[] a) throws IOException {
      a[0] = null;
      if (count > 10) {
        throw new IOException();
      }
    }

    @SideEffectsOnly("#1")
    void clearChildFOrThrow(Holder holder) throws IOException {
      if (holder.child != null) {
        holder.child.f = null;
      }
      if (count > 10) {
        throw new IOException();
      }
    }

    @SideEffectsOnly("#1")
    void clearThroughGetterOrThrow(FinalHolder holder) throws IOException {
      holder.child().f = null;
      if (count > 10) {
        throw new IOException();
      }
    }

    // The contract permits a modification of `inner`'s enclosing instance.
    @SideEffectsOnly("#1")
    void modifyInnerOrThrow(InnerSubclass inner) throws IOException {
      if (count > 10) {
        throw new IOException();
      }
    }

    @SideEffectFree
    void sefAccept(int i) {}

    @SideEffectFree
    void sefAcceptLong(long l) {}

    @SideEffectFree
    void sefAcceptObject(@Nullable Object o) {}
  }

  static class Child {
    @Nullable Counter f;
  }

  static class Holder {
    @Nullable Child child;
  }

  // `other` might be `holder.child`, which is reachable from `holder`, so the call might make its
  // receiver null, though the types of `other` and `holder` are unrelated.
  void sideEffectsOnlyReceiverReachableFromArgument(Child other, Holder holder) throws IOException {
    // :: error: (dereference.of.nullable)
    other.f.clearChildFOrThrow(holder);
    // :: error: (dereference.of.nullable)
    other.f.toString();
  }

  void sideEffectsOnlyReceiverReachableFromArgumentInHandler(Child other, Holder holder) {
    try {
      // :: error: (dereference.of.nullable)
      other.f.clearChildFOrThrow(holder);
    } catch (IOException e) {
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }
  }

  static final class FinalChild {
    @Nullable Counter f;
  }

  static final FinalChild SHARED_CHILD = new FinalChild();

  // A FinalHolder has no instance fields, but a side-effect-free method's result counts as reached
  // through its receiver, so a method that may modify a FinalHolder may modify the FinalChild that
  // child() returns.
  static final class FinalHolder {
    @SideEffectFree
    FinalChild child() {
      return SHARED_CHILD;
    }
  }

  static final class Clearer {
    @SideEffectsOnly("#1")
    int clearThroughGetterAndReturn(FinalHolder holder) {
      holder.child().f = null;
      return 0;
    }
  }

  // `other` might be `holder.child()`, so the call might make its receiver null, though `other`
  // and `holder` have unrelated final types and FinalHolder has no instance fields.
  void sideEffectsOnlyReceiverReachableThroughGetter(FinalChild other, FinalHolder holder)
      throws IOException {
    // :: error: (dereference.of.nullable)
    other.f.clearThroughGetterOrThrow(holder);
    // :: error: (dereference.of.nullable)
    other.f.toString();
  }

  void sideEffectsOnlyReceiverReachableThroughGetterInHandler(
      FinalChild other, FinalHolder holder) {
    try {
      // :: error: (dereference.of.nullable)
      other.f.clearThroughGetterOrThrow(holder);
    } catch (IOException e) {
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }
  }

  // The argument might make the receiver null.  Its int result is widened to a long.
  void sideEffectsOnlyReceiverReachableThroughGetterInArgument(
      FinalChild other, FinalHolder holder, Clearer clearer) {
    // :: error: (dereference.of.nullable)
    other.f.sefAcceptLong(clearer.clearThroughGetterAndReturn(holder));
    // :: error: (dereference.of.nullable)
    other.f.toString();
  }

  static class Enclosing {
    @Nullable Counter f;

    class Inner {}
  }

  // InnerSubclass is a final static class with no fields, but each of its instances refers to an
  // enclosing instance of Enclosing, which it inherits from the inner class Inner.
  static final class InnerSubclass extends Enclosing.Inner {
    InnerSubclass(Enclosing enclosing) {
      enclosing.super();
    }
  }

  // `other` might be the enclosing instance of `inner`, so the call might make its receiver null,
  // though `other` and `inner` have unrelated types.
  void sideEffectsOnlyReceiverIsInheritedEnclosingInstance(Enclosing other, InnerSubclass inner)
      throws IOException {
    // :: error: (dereference.of.nullable)
    other.f.modifyInnerOrThrow(inner);
    // :: error: (dereference.of.nullable)
    other.f.toString();
  }

  // `a[i]` and `a[0]` are the same element if `i` is 0, so the call might make its receiver null.
  void sideEffectsOnlyReceiverArrayElement(@Nullable Counter[] a, int i) throws IOException {
    // :: error: (dereference.of.nullable)
    a[i].clearElement0OrThrow(a);
    // :: error: (dereference.of.nullable)
    a[i].toString();
  }

  // `a[1]` and `a[0]` are different elements, so the call cannot make its receiver null.
  void sideEffectsOnlyReceiverOtherArrayElement(@Nullable Counter[] a) throws IOException {
    // :: error: (dereference.of.nullable)
    a[1].clearElement0OrThrow(a);
    a[1].toString();
  }

  void sideEffectsOnlyReceiverOtherArrayElementInHandler(@Nullable Counter[] a) {
    try {
      // :: error: (dereference.of.nullable)
      a[1].clearElement0OrThrow(a);
    } catch (IOException e) {
      a[1].toString();
    }
  }

  void sideEffectsOnlyReceiverSameArrayElement(@Nullable Counter[] a) throws IOException {
    // :: error: (dereference.of.nullable)
    a[0].clearElement0OrThrow(a);
    // :: error: (dereference.of.nullable)
    a[0].toString();
  }

  // `a[1][0]` and `a[0][0]` are the same element if `a[1]` and `a[0]` are the same array.
  void sideEffectsOnlyReceiverNestedArrayElement(@Nullable Counter[][] a) throws IOException {
    // :: error: (dereference.of.nullable)
    a[1][0].clearElement0OrThrow(a[0]);
    // :: error: (dereference.of.nullable)
    a[1][0].toString();
  }

  void sideEffectsOnlyReceiverArrayElementInHandler(@Nullable Counter[] a, int i) {
    try {
      // :: error: (dereference.of.nullable)
      a[i].clearElement0OrThrow(a);
    } catch (IOException e) {
      // :: error: (dereference.of.nullable)
      a[i].toString();
    }
  }

  // bump() writes the scalar field `a[i].count`, not the element `a[i]`, so it cannot make its
  // receiver null.
  void sideEffectsOnlyScalarFieldOfArrayElement(@Nullable Counter[] a, int i) {
    // :: error: (dereference.of.nullable)
    a[i].bump();
    a[i].toString();
  }

  void sideEffectsOnlyScalarFieldOfArrayElementInHandler(@Nullable Counter[] a, int i) {
    try {
      // :: error: (dereference.of.nullable)
      a[i].bumpOrThrow();
    } catch (IOException e) {
      a[i].toString();
    }
  }

  // The argument writes `a[i].count`, which is not the element `a[0]`, even if `i` is 0.
  void sideEffectsOnlyArgumentScalarFieldOfArrayElement(@Nullable Counter[] a, int i) {
    // :: error: (dereference.of.nullable) :: error: (dereference.of.nullable)
    a[0].sefAccept(a[i].bumpAndGet());
    a[0].toString();
  }

  @Nullable Counter f;

  void sideEffectsOnlyOtherState() {
    // :: error: (dereference.of.nullable)
    f.bump();
    f.toString();
  }

  // A handler for an exception that the invoked method throws may assume that the receiver is
  // non-null, if the method cannot change the receiver expression.
  void sideEffectsOnlyOtherStateInHandler() {
    try {
      // :: error: (dereference.of.nullable)
      f.bumpOrThrow();
    } catch (IOException e) {
      f.toString();
    }
  }

  void arbitrarySideEffectsInHandler() {
    try {
      // :: error: (dereference.of.nullable)
      f.unannotatedOrThrow();
    } catch (IOException e) {
      // :: error: (dereference.of.nullable)
      f.toString();
    }
  }

  // The argument produces two stores, one for each value of the comparison.
  void sideEffectsOnlyOtherStateConditionalArgument(@Nullable Object x) {
    // :: error: (dereference.of.nullable)
    f.bumpIf(x != null);
    f.toString();
  }

  void sideEffectsOnlyReceiverHolder() {
    // :: error: (dereference.of.nullable)
    f.clear(this);
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  @Nullable ReceiverRefinementSideEffectsOnly self;

  @SideEffectsOnly("this")
  void changeThis() {}

  // The method might change self.self, which is this.self if self is an alias of this.
  void sideEffectsOnlyReceiverAliasesThis() {
    // :: error: (dereference.of.nullable)
    self.changeThis();
    // :: error: (dereference.of.nullable)
    self.toString();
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

  // The int that tick() returns is widened to long.
  void sideEffectsOnlyArgumentOtherStateWidened() {
    // :: error: (dereference.of.nullable)
    f.sefAcceptLong(tick());
    f.toString();
  }

  void sideEffectsOnlyArgumentReceiver() {
    // :: error: (dereference.of.nullable)
    f.sefAccept(clearF());
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  @SideEffectsOnly("#1[0]")
  static int clearElement0(@Nullable Counter[] a) {
    a[0] = null;
    return 0;
  }

  // `a[i]` and `a[0]` are the same element if `i` is 0.
  void sideEffectsOnlyArgumentArrayElement(@Nullable Counter[] a, int i) {
    // :: error: (dereference.of.nullable)
    a[i].sefAccept(clearElement0(a));
    // :: error: (dereference.of.nullable)
    a[i].toString();
  }

  // `a[1]` and `a[0]` are different elements.
  void sideEffectsOnlyArgumentOtherArrayElement(@Nullable Counter[] a) {
    // :: error: (dereference.of.nullable)
    a[1].sefAccept(clearElement0(a));
    a[1].toString();
  }

  @SideEffectsOnly("#1[0]")
  static int clearRow0Element1(@Nullable Counter[][] a) {
    a[0][1] = null;
    return 0;
  }

  // `a[0]` and `a[1]` might be the same row, so a write through `a[0]` might change `a[1][1]`.
  void sideEffectsOnlyArgumentAliasedRow(@Nullable Counter[][] a) {
    // :: error: (dereference.of.nullable)
    a[1][1].sefAccept(clearRow0Element1(a));
    // :: error: (dereference.of.nullable)
    a[1][1].toString();
  }

  // `row` might be `a[0]`, so a write through `a[0]` might change `row[1]`, though the indices of
  // `row[1]` and `a[0]` differ.
  void sideEffectsOnlyArgumentRowAlias(@Nullable Counter[][] a) {
    @Nullable Counter[] row = a[0];
    // :: error: (dereference.of.nullable)
    row[1].sefAccept(clearRow0Element1(a));
    // :: error: (dereference.of.nullable)
    row[1].toString();
  }

  @SideEffectsOnly("this")
  int clearThisF() {
    f = null;
    return 0;
  }

  // `other` might be `this`, so clearThisF() might change `other.f`.
  void sideEffectsOnlyArgumentAliasedBase(ReceiverRefinementSideEffectsOnly other) {
    // :: error: (dereference.of.nullable)
    other.f.sefAccept(clearThisF());
    // :: error: (dereference.of.nullable)
    other.f.toString();
  }

  @Nullable ReceiverRefinementSideEffectsOnly child;

  // Assigning `child` replaces the reference that it holds without writing through the object
  // that it held, which might be `other`.  So the assignment cannot change `other.f`.
  void argumentAssignsFieldOfSameType(
      ReceiverRefinementSideEffectsOnly other, ReceiverRefinementSideEffectsOnly replacement) {
    // :: error: (dereference.of.nullable)
    other.f.sefAcceptObject(child = replacement);
    other.f.toString();
  }

  int n;

  @SideEffectsOnly("this.n")
  int bumpN() {
    return n++;
  }

  // bumpN() writes only the scalar field `this.n`, so it cannot change `other.f`.
  void sideEffectsOnlyArgumentScalarField(ReceiverRefinementSideEffectsOnly other) {
    // :: error: (dereference.of.nullable)
    other.f.sefAccept(bumpN());
    other.f.toString();
  }

  void arbitrarySideEffectsArgument() {
    // :: error: (dereference.of.nullable)
    f.sefAccept(unannotatedInt());
    // :: error: (dereference.of.nullable)
    f.toString();
  }

  static class SuperReceiver extends ReceiverRefinementSideEffectsOnly {
    // `clearF()` is annotated `@SideEffectsOnly("this.f")`, which is the field that `super.f`
    // denotes.
    void sideEffectsOnlyArgumentSuperReceiver() {
      // :: error: (dereference.of.nullable)
      super.f.sefAccept(clearF());
      // :: error: (dereference.of.nullable)
      super.f.toString();
    }
  }
}
