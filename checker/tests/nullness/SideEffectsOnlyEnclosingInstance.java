// At a call to a method whose `@SideEffectsOnly` annotation lists an enclosing instance, the method
// side-effects the enclosing instance of the receiver, not the receiver.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SideEffectsOnlyEnclosingInstance {

  @Nullable Object f;
  @Nullable String s;
  @Nullable Object g;

  class Inner {
    @SideEffectsOnly("SideEffectsOnlyEnclosingInstance.this")
    void clear() {
      f = null;
    }

    @SideEffectsOnly("SideEffectsOnlyEnclosingInstance.this.f")
    void clearField() {
      f = null;
    }

    @SideEffectsOnly("SideEffectsOnlyEnclosingInstance.this.s")
    void clearStringField() {
      s = null;
    }

    // `this` covers the enclosing instance, which is reached through `this`.
    @SideEffectsOnly("this")
    void clearThroughThis() {
      f = null;
    }

    void callOnThis() {
      f = new Object();
      clear();
      // :: error: (dereference.of.nullable)
      f.toString();
    }

    // `other` might be the enclosing instance of `this`.
    void callOnThisMightClearOther(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      clear();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }

    void callOnThisMightClearOtherField(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      clearField();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }

    void callThroughThisMightClearOther(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      clearThroughThis();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }

    // When the receiver is `this`, only the refinements of objects that might be `this` or its
    // enclosing instances are discarded.  `nested` cannot be one of them.
    void callOnThisKeepsNested(Nested nested) {
      nested.g = new Object();
      clear();
      nested.g.toString();
      clearStringField();
      nested.g.toString();
      clearThroughThis();
      nested.g.toString();
    }

    // The field `f`, whose type is Object, might hold `nested`.
    void callOnThisMightClearFieldValue(Nested nested) {
      nested.g = new Object();
      clearField();
      // :: error: (dereference.of.nullable)
      nested.g.toString();
    }
  }

  // The enclosing instance of the `Inner` part is `owner`, not that of this object.
  class OtherOwner extends Inner {
    final SideEffectsOnlyEnclosingInstance owner;

    OtherOwner(SideEffectsOnlyEnclosingInstance owner) {
      owner.super();
      this.owner = owner;
    }

    void callInherited(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      clear();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }

    void callSuper(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      super.clear();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }

    // `this` covers `owner`, which `other` might be.
    void callInheritedThroughThis(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      clearThroughThis();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }

    void callSuperThroughThis(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      super.clearThroughThis();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }
  }

  static void callOnParameter(SideEffectsOnlyEnclosingInstance outer, Inner inner) {
    outer.f = new Object();
    inner.clear();
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  static void callOnParameterField(SideEffectsOnlyEnclosingInstance outer, Inner inner) {
    outer.f = new Object();
    inner.clearField();
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  static void callThroughThisOnParameter(SideEffectsOnlyEnclosingInstance outer, Inner inner) {
    outer.f = new Object();
    inner.clearThroughThis();
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1")
  static void clearArgument(Inner inner) {
    inner.clearThroughThis();
  }

  static void callWithArgument(SideEffectsOnlyEnclosingInstance outer, Inner inner) {
    outer.f = new Object();
    clearArgument(inner);
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1[0]")
  static void clearFirst(Inner... inners) {
    inners[0].clearThroughThis();
  }

  static void callWithVarargsElement(SideEffectsOnlyEnclosingInstance outer, Inner inner) {
    outer.f = new Object();
    clearFirst(inner, outer.new Inner());
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1[0]")
  static void clearFirstRow(Inner[]... rows) {
    rows[0][0].clearThroughThis();
  }

  static void callWithNestedArray(
      SideEffectsOnlyEnclosingInstance outer, Inner[] row1, Inner[] row2) {
    outer.f = new Object();
    clearFirstRow(row1, row2);
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1.inner")
  static void clearFieldValue(Nested nested) {
    nested.inner.clearThroughThis();
  }

  static void callWithFieldValue(SideEffectsOnlyEnclosingInstance outer, Nested nested) {
    outer.f = new Object();
    clearFieldValue(nested);
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1.s")
  static void clearOtherFieldValue(Nested nested) {
    nested.s = null;
  }

  // The type of `nested.s` has no enclosing instance.
  static void callWithOtherFieldValue(SideEffectsOnlyEnclosingInstance outer, Nested nested) {
    outer.f = new Object();
    clearOtherFieldValue(nested);
    outer.f.toString();
  }

  @SideEffectsOnly("#1")
  static <T extends Inner> void clearTypeVariable(T value) {
    value.clearThroughThis();
  }

  static void callWithTypeVariable(SideEffectsOnlyEnclosingInstance outer, Inner inner) {
    outer.f = new Object();
    clearTypeVariable(inner);
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1")
  static <T extends Inner & Marker> void clearIntersection(T[] values) {
    values[0].clearThroughThis();
  }

  static <T extends Inner & Marker> void callWithIntersection(
      SideEffectsOnlyEnclosingInstance outer, T[] values) {
    outer.f = new Object();
    clearIntersection(values);
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  static class Box<T> {
    final T value;

    Box(T value) {
      this.value = value;
    }

    @Pure
    T get() {
      return value;
    }
  }

  static class InnerBox<T extends Inner> {
    final T value;

    InnerBox(T value) {
      this.value = value;
    }

    @Pure
    T get() {
      return value;
    }
  }

  @SideEffectsOnly("#1.get()")
  static void clearWildcard(Box<? extends Inner> box) {
    box.get().clearThroughThis();
  }

  static void callWithWildcard(SideEffectsOnlyEnclosingInstance outer, Box<? extends Inner> box) {
    outer.f = new Object();
    clearWildcard(box);
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  // The bound of the wildcard is that of the type parameter of `InnerBox`.
  @SideEffectsOnly("#1.get()")
  static void clearUnboundedWildcard(InnerBox<?> box) {
    box.get().clearThroughThis();
  }

  static void callWithUnboundedWildcard(SideEffectsOnlyEnclosingInstance outer, InnerBox<?> box) {
    outer.f = new Object();
    clearUnboundedWildcard(box);
    // :: error: (dereference.of.nullable)
    outer.f.toString();
  }

  @SideEffectsOnly("#1.get()")
  static void clearNestedWildcard(Box<? extends Nested> box) {
    box.get().g = null;
  }

  // `Nested` has no enclosing instance.
  static void callWithNestedWildcard(
      SideEffectsOnlyEnclosingInstance outer, Box<? extends Nested> box) {
    outer.f = new Object();
    clearNestedWildcard(box);
    outer.f.toString();
  }

  static class TopLevelBase {
    @SideEffectsOnly("this")
    void callHook() {
      hook();
    }

    @SideEffectsOnly("this")
    void hook() {}
  }

  // The superclass has no enclosing instance, but the callee can reach that of `this`.
  class InnerWithTopLevelBase extends TopLevelBase {
    @Override
    @SideEffectsOnly("this")
    void hook() {
      f = null;
    }

    void callSuper(SideEffectsOnlyEnclosingInstance other) {
      other.f = new Object();
      super.callHook();
      // :: error: (dereference.of.nullable)
      other.f.toString();
    }

    void callSuperKeepsNested(Nested nested) {
      nested.g = new Object();
      super.callHook();
      nested.g.toString();
    }
  }

  @SideEffectsOnly("#1")
  static void clearNested(Nested nested) {
    nested.g = null;
  }

  // The second initializer has no representation as a Java expression, but it is irrelevant.
  static void callWithElementOfNewArray(
      SideEffectsOnlyEnclosingInstance outer, Nested nested, Object other) {
    outer.s = "hello";
    nested.s = "hello";
    clearNested((new Nested[] {nested, (Nested) other})[0]);
    outer.s.toString();
    // :: error: (dereference.of.nullable)
    nested.s.toString();
  }

  interface Marker {}

  static class Nested {
    final Inner inner;

    @Nullable Object g;
    @Nullable String s;

    Nested(Inner inner) {
      this.inner = inner;
    }

    @SideEffectsOnly("this")
    void clearOwn() {
      g = null;
    }
  }

  // A static class has no enclosing instance.
  static void callOnStaticNested(SideEffectsOnlyEnclosingInstance outer, Nested nested) {
    outer.f = new Object();
    nested.clearOwn();
    outer.f.toString();
  }

  // The superclass of `InnerSubclass` is also its enclosing class.
  class InnerSubclass extends SideEffectsOnlyEnclosingInstance {
    // `super.s` is a field of `this`, not of the enclosing instance.
    @SideEffectsOnly("super.s")
    void clearSuperField() {
      super.s = null;
    }
  }

  static void callSuperField(SideEffectsOnlyEnclosingInstance outer, InnerSubclass inner) {
    inner.s = "";
    outer.g = new Object();
    inner.clearSuperField();
    outer.g.toString();
    // :: error: (dereference.of.nullable)
    inner.s.toString();
  }

  void callFromOuter(Inner inner) {
    f = new Object();
    inner.clear();
    // :: error: (dereference.of.nullable)
    f.toString();
  }
}
