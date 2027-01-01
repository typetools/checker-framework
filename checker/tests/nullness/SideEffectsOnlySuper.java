// Tests of `@SideEffectsOnly` and `super`:
//  * A `@SideEffectsOnly("this")` method that is called via `super` side-effects the object that
//    the caller denotes as `this`, so the call discards the refinement of each of that object's
//    fields.
//  * A call that side-effects `this` discards the refinement of a stored expression written with
//    `super`, such as `super.f`.
//  * `super` in a callee's `@SideEffectsOnly` annotation denotes the callee's receiver, not the
//    caller's `this`.
//  * A callee's `super.m(#1)` is not over-approximated by the receiver, because `m` might return
//    its argument.
//  * A callee's `super.get()` is not over-approximated by the receiver alone, because `get` might
//    return an object that the receiver does not reach, such as the value of a static field.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SideEffectsOnlySuper {

  static class Super {
    @Nullable Object f;

    @SideEffectsOnly("this")
    void clear() {
      f = null;
    }
  }

  static class Sub extends Super {
    void viaSuper() {
      f = new Object();
      super.clear();
      // :: error: (dereference.of.nullable)
      f.toString();
    }

    void viaThis() {
      f = new Object();
      this.clear();
      // :: error: (dereference.of.nullable)
      f.toString();
    }
  }

  static class Box {
    @Nullable Object content;
  }

  static class Super2 {
    @Nullable Object f;
    Box box = new Box();

    @Pure
    Box get() {
      return box;
    }
  }

  static class HidingSub extends Super2 {
    // Hides `Super2.f`.
    @Nullable Object f;

    Box otherBox = new Box();

    @Override
    @Pure
    Box get() {
      return otherBox;
    }

    @SideEffectsOnly("super.f")
    void clearSuperF() {
      super.f = null;
    }

    // `super.get()` is `box`.
    @SideEffectsOnly("super.get()")
    void clearSuperGet() {
      super.get().content = null;
    }

    @SideEffectsOnly("this")
    void clearAll() {
      super.f = null;
      super.get().content = null;
    }

    // `this.f` denotes `HidingSub.f`, not `Super2.f`.
    @SideEffectsOnly("this.f")
    void clearF() {
      f = null;
    }

    // A call that side-effects `this` discards the refinement of an expression written with
    // `super`, such as `super.f`.
    void refinesSuperF() {
      super.f = new Object();
      clearAll();
      // :: error: (dereference.of.nullable)
      super.f.toString();
    }

    void refinesSuperGet() {
      super.get().content = new Object();
      clearAll();
      // :: error: (dereference.of.nullable)
      super.get().content.toString();
    }

    // The receiver is this method's own `this`, so the callee's `super.get()` is this method's
    // `super.get()`.
    // The call does not discard every refinement:  it keeps that of `local.content`, which the
    // callee cannot reach.
    void refinesSuperGetClearedBySuperGet() {
      Box local = new Box();
      local.content = new Object();
      super.get().content = new Object();
      clearSuperGet();
      // :: error: (dereference.of.nullable)
      super.get().content.toString();
      local.content.toString();
    }

    // `super.get()` returns `box`, so a call that side-effects `super.get()` might side-effect
    // `box`.
    void refinesBoxClearedBySuperGet() {
      box.content = new Object();
      clearSuperGet();
      // :: error: (dereference.of.nullable)
      box.content.toString();
    }

    // A call that side-effects only `HidingSub.f` keeps the refinement of `super.f`, which
    // denotes `Super2.f`.
    void superFSurvivesClearF() {
      super.f = new Object();
      clearF();
      super.f.toString();
    }

    // `s` might be `this`, so the call might side-effect the caller's `Super2.f`.
    void clearsPossiblyThisSuperF(HidingSub s) {
      super.f = new Object();
      s.clearSuperF();
      // :: error: (dereference.of.nullable)
      super.f.toString();
    }

    // `t` might be `this`, so a call that side-effects the caller's `Super2.f` might side-effect
    // `t`'s.
    void clearsSuperFOfPossiblyThis(Super2 t) {
      t.f = new Object();
      clearSuperF();
      // :: error: (dereference.of.nullable)
      t.f.toString();
    }

    // `s` might be `this`, but the call side-effects `Super2.f`, not `HidingSub.f`.
    void hidingFSurvivesClearsPossiblyThisSuperF(HidingSub s) {
      f = new Object();
      s.clearSuperF();
      f.toString();
    }
  }

  static class NonHidingSub extends Super2 {
    @SideEffectsOnly("super.f")
    void clearSuperF() {
      super.f = null;
    }

    // `s` might be `this`, so the call might side-effect the caller's `f`.
    void clearsPossiblyThisF(NonHidingSub s) {
      f = new Object();
      s.clearSuperF();
      // :: error: (dereference.of.nullable)
      f.toString();
    }
  }

  static class Caller extends Super2 {
    // The callee side-effects `s`'s `Super2.f`, not the caller's.
    void clearsOtherSuperF(HidingSub s) {
      f = new Object();
      s.clearSuperF();
      f.toString();
    }

    // The callee side-effects `s.box.content`.
    void clearsOtherSuperGet(HidingSub s) {
      s.box.content = new Object();
      s.clearSuperGet();
      // :: error: (dereference.of.nullable)
      s.box.content.toString();
    }

    // The callee side-effects only what `s` reaches, which does not include the caller's `f`.
    void clearsOtherSuperGetKeepsOwnField(HidingSub s) {
      f = new Object();
      s.clearSuperGet();
      f.toString();
    }
  }

  static Box GLOBAL = new Box();

  static class GlobalBase {
    @Pure
    Box get() {
      return GLOBAL;
    }
  }

  static class GlobalSub extends GlobalBase {
    Box mine = new Box();

    @Override
    @Pure
    Box get() {
      return mine;
    }

    // `super.get()` is `GLOBAL`, which the receiver does not reach.
    @SideEffectsOnly("super.get()")
    void clearSuperGet() {
      super.get().content = null;
    }
  }

  static class GlobalCaller {
    @Nullable Object f;

    // The callee side-effects `GLOBAL.content`, so over-approximating its effect by the receiver
    // `s` alone would be unsound.
    void clearsStaticViaSuperGet(GlobalSub s) {
      GLOBAL.content = new Object();
      s.clearSuperGet();
      // :: error: (dereference.of.nullable)
      GLOBAL.content.toString();
    }

    // The callee side-effects only what `s.get()` might return, which does not include the
    // caller's `f`.
    void keepsOwnFieldAfterSuperGet(GlobalSub s) {
      f = new Object();
      s.clearSuperGet();
      f.toString();
    }
  }

  static class FinalGetBase {
    Box box = new Box();

    @Pure
    final Box get() {
      return box;
    }
  }

  static class FinalGetSub extends FinalGetBase {
    // `get()` is final, so `super.get()` is `this.get()`.
    @SideEffectsOnly("super.get()")
    void clearSuperGet() {
      super.get().content = null;
    }
  }

  static class FinalGetCaller {
    // `s.get()` is `s.box`.
    void clearsFieldViaFinalSuperGet(FinalGetSub s) {
      s.box.content = new Object();
      s.clearSuperGet();
      // :: error: (dereference.of.nullable)
      s.box.content.toString();
    }
  }

  interface BoxHolder {
    @Pure
    Box get();

    @SideEffectsOnly("this.get()")
    default void change() {
      get().content = null;
    }
  }

  static class BoxHolderImpl implements BoxHolder {
    Box box = new Box();

    @Override
    @Pure
    public Box get() {
      return box;
    }

    // `BoxHolder.super` is this object, just as `super` is.
    void viaQualifiedSuper() {
      get().content = new Object();
      BoxHolder.super.change();
      // :: error: (dereference.of.nullable)
      get().content.toString();
    }

    void viaThis() {
      get().content = new Object();
      this.change();
      // :: error: (dereference.of.nullable)
      get().content.toString();
    }
  }

  static class Super3 {
    @Pure
    Box pick(Box b) {
      return b;
    }
  }

  static class PickSub extends Super3 {
    Box mine = new Box();

    @Override
    @Pure
    Box pick(Box b) {
      return mine;
    }

    // `super.pick(#1)` is the argument, which the receiver does not reach.
    @SideEffectsOnly("super.pick(#1)")
    void clearSuperPick(Box b) {
      super.pick(b).content = null;
    }

    // The receiver is this method's own `this`, so the callee's `super.pick(#1)` is this method's
    // `super.pick(b)`, which is `b`.
    // The call does not discard every refinement:  it keeps that of `local.content`, which the
    // callee cannot reach.
    void clearsArgumentOnOwnReceiver(Box b) {
      Box local = new Box();
      local.content = new Object();
      b.content = new Object();
      clearSuperPick(b);
      // :: error: (dereference.of.nullable)
      b.content.toString();
      local.content.toString();
    }
  }

  static class FinalPickBase {
    @Pure
    final Box pick(Box b) {
      return b;
    }
  }

  static class FinalPickSub extends FinalPickBase {
    // `pick` is final, so `super.pick(#1)` is `this.pick(#1)`, which is the argument.
    @SideEffectsOnly("super.pick(#1)")
    void clearSuperPick(Box b) {
      super.pick(b).content = null;
    }
  }

  static class FinalPickCaller {
    // The callee side-effects `s.pick(b)`, which might be `b`.
    void clearsArgumentViaFinalSuperPick(FinalPickSub s, Box b) {
      b.content = new Object();
      s.clearSuperPick(b);
      // :: error: (dereference.of.nullable)
      b.content.toString();
    }
  }

  static class IndexBase {
    @Pure
    int index() {
      return 0;
    }
  }

  static class IndexSub extends IndexBase {
    Box[] boxes = {new Box()};

    // `super.index()` is 0.
    @SideEffectsOnly("this.boxes[super.index()]")
    void clearIndexed() {
      boxes[super.index()].content = null;
    }

    // The callee's `this.boxes[super.index()]` might be `boxes[0]`, though the two expressions
    // differ.
    void refinesElementClearedByIndexedSuper() {
      boxes[0].content = new Object();
      clearIndexed();
      // :: error: (dereference.of.nullable)
      boxes[0].content.toString();
    }
  }

  static class IndexCaller {
    // The callee's `this.boxes[super.index()]` might be `alias[0]`.
    void refinesAliasOfElementClearedByIndexedSuper(IndexSub s) {
      Box[] alias = s.boxes;
      alias[0].content = new Object();
      s.clearIndexed();
      // :: error: (dereference.of.nullable)
      alias[0].content.toString();
    }
  }

  static class IndexFieldBase {
    int index = 0;
  }

  static class IndexFieldSub extends IndexFieldBase {
    Box[] boxes = {new Box()};
    @Nullable Object other;

    // `super.index` is the field `this.index`.
    @SideEffectsOnly("this.boxes[super.index]")
    void clearIndexedByField() {
      boxes[super.index].content = null;
    }

    // The callee's `this.boxes[super.index]` is `this.boxes[this.index]`, which the caller can
    // write, so the call does not discard every refinement:  it keeps those of `other` and
    // `local.content`, which the callee cannot reach.
    void keepsUnrelatedRefinement() {
      Box local = new Box();
      local.content = new Object();
      other = new Object();
      clearIndexedByField();
      other.toString();
      local.content.toString();
    }
  }

  static class PickCaller {
    // The callee side-effects `b`, so over-approximating its effect by the receiver `s` would be
    // unsound.
    void clearsArgument(PickSub s, Box b) {
      b.content = new Object();
      s.clearSuperPick(b);
      // :: error: (dereference.of.nullable)
      b.content.toString();
    }
  }
}
