// A top-level class that extends an inner class inherits the annotations of the inner class's
// methods.  An inherited annotation that names the inner class's enclosing instance does not name
// `this`: it names the enclosing instance of the inner-class part of the receiver, which code in
// the subclass cannot name.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

class TopLevelSubclassOfInnerSeonlyOuter {
  int n;

  class Parent {
    int count;

    @SideEffectFree
    Parent() {}

    @SideEffectsOnly("TopLevelSubclassOfInnerSeonlyOuter.this")
    void bumpOuter() {
      n++;
    }
  }
}

public class TopLevelSubclassOfInnerSeonly extends TopLevelSubclassOfInnerSeonlyOuter.Parent {
  TopLevelSubclassOfInnerSeonly(TopLevelSubclassOfInnerSeonlyOuter outer) {
    outer.super();
  }

  // A constructor's call of a method that may modify `this` may modify the enclosing instance of
  // the `Parent` part of the object under construction, which is `outer` and which existed before
  // the call.
  @SideEffectsOnly("this")
  TopLevelSubclassOfInnerSeonly(TopLevelSubclassOfInnerSeonlyOuter outer, int i) {
    outer.super();
    // :: error: (purity.incorrect.sideeffectsonly)
    touch();
  }

  @SideEffectsOnly("#1")
  TopLevelSubclassOfInnerSeonly(TopLevelSubclassOfInnerSeonlyOuter outer, long l) {
    outer.super();
    touch();
  }

  // The constructor to which this one delegates determines the enclosing instance of the `Parent`
  // part, so it cannot be written here.
  @SideEffectsOnly("#1")
  TopLevelSubclassOfInnerSeonly(TopLevelSubclassOfInnerSeonlyOuter outer, String s) {
    this(outer, 0L);
    // :: error: (purity.unknown.sideeffectsonly)
    touch();
  }

  // A callee that may modify the array may modify the enclosing instance of the `Parent` part of
  // its element, which is `outer`.
  @SideEffectsOnly("#1")
  TopLevelSubclassOfInnerSeonly(TopLevelSubclassOfInnerSeonlyOuter outer, boolean b) {
    outer.super();
    touchFirst(new TopLevelSubclassOfInnerSeonly[] {this});
  }

  @SideEffectsOnly("this")
  TopLevelSubclassOfInnerSeonly(TopLevelSubclassOfInnerSeonlyOuter outer, double d) {
    outer.super();
    // :: error: (purity.incorrect.sideeffectsonly)
    touchFirst(new TopLevelSubclassOfInnerSeonly[] {this});
  }

  @SideEffectsOnly("#1")
  static void touchFirst(TopLevelSubclassOfInnerSeonly[] a) {
    a[0].touch();
  }

  // The annotation permits modification of the enclosing instance of the `Parent` part, so it
  // permits modification of an array that holds the object under construction.
  @SideEffectsOnly("#1")
  TopLevelSubclassOfInnerSeonly(TopLevelSubclassOfInnerSeonlyOuter outer, char c) {
    outer.super();
    touchAll(new TopLevelSubclassOfInnerSeonly[] {this});
    touchAll(new TopLevelSubclassOfInnerSeonly[] {self()});
  }

  @SideEffectsOnly("this")
  TopLevelSubclassOfInnerSeonly(TopLevelSubclassOfInnerSeonlyOuter outer, short s) {
    outer.super();
    // :: error: (purity.incorrect.sideeffectsonly)
    touchAll(new TopLevelSubclassOfInnerSeonly[] {this});
    // :: error: (purity.incorrect.sideeffectsonly)
    touchAll(new TopLevelSubclassOfInnerSeonly[] {self()});
  }

  // The enclosing instance of the `Parent` part cannot be written here, so it is not known to be
  // permitted.
  @SideEffectsOnly("#1")
  TopLevelSubclassOfInnerSeonly(TopLevelSubclassOfInnerSeonlyOuter outer, float f) {
    this(outer, 0L);
    // :: error: (purity.incorrect.sideeffectsonly)
    touchAll(new TopLevelSubclassOfInnerSeonly[] {this});
  }

  @Pure
  TopLevelSubclassOfInnerSeonly self() {
    return this;
  }

  @SideEffectsOnly("#1")
  static void touchAll(TopLevelSubclassOfInnerSeonly[] a) {
    a[0].touch();
  }

  // The enclosing instance of the `Parent` part is reached through `this`.
  @SideEffectsOnly("this")
  void touch() {
    bumpOuter();
  }

  // The inherited annotation does not permit modifying `this`.
  @Override
  void bumpOuter() {
    // :: error: (purity.incorrect.sideeffectsonly)
    this.count++;
  }
}
