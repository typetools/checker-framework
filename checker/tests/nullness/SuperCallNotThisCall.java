// `super.m()` invokes the superclass's `m` directly, whereas `this.m()` dispatches on the run-time
// class of the receiver, which might override `m`.  So the two calls can return different objects,
// and a refinement of an expression that contains one of them does not apply to the corresponding
// expression that contains the other, unless no class overrides `m`.

import org.checkerframework.checker.nullness.qual.EnsuresNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.RequiresNonNull;
import org.checkerframework.dataflow.qual.Pure;

public class SuperCallNotThisCall {

  static class Box {
    @Nullable Object content;
  }

  static class Super {
    Box box1 = new Box();

    @Pure
    Box get() {
      return box1;
    }

    @Pure
    final Box getFinal() {
      return box1;
    }

    @EnsuresNonNull("get().content")
    void init() {
      get().content = new Object();
    }

    @RequiresNonNull("get().content")
    void requiresContent() {}
  }

  static class Sub extends Super {
    void superRefinementDoesNotApplyToThis() {
      super.get().content = new Object();
      // :: error: (dereference.of.nullable)
      this.get().content.toString();
    }

    void thisRefinementDoesNotApplyToSuper() {
      this.get().content = new Object();
      // :: error: (dereference.of.nullable)
      super.get().content.toString();
    }

    void superRefinementAppliesToSuper() {
      super.get().content = new Object();
      super.get().content.toString();
    }

    // `getFinal()` cannot be overridden, so `super.getFinal()` and `this.getFinal()` are the same.
    void finalMethodRefinementAppliesToThis() {
      super.getFinal().content = new Object();
      this.getFinal().content.toString();
    }

    // Within a method that is called as `super.init()`, `get()` dispatches on the run-time class of
    // the receiver, just as the caller's `get()` does.
    void superPostconditionAppliesToThis() {
      super.init();
      get().content.toString();
      this.get().content.toString();
      // :: error: (dereference.of.nullable)
      super.get().content.toString();
    }

    void thisSatisfiesSuperPrecondition() {
      this.get().content = new Object();
      super.requiresContent();
    }

    void superDoesNotSatisfySuperPrecondition() {
      super.get().content = new Object();
      // :: error: (contracts.precondition)
      super.requiresContent();
    }
  }

  // No subclass of `FinalSub` exists, and `FinalSub` does not override `get()`, so `super.get()`
  // and `this.get()` are the same.  The Checker Framework conservatively treats them as different,
  // because whether two calls are the same depends only on whether the method can be overridden.
  static final class FinalSub extends Super {
    void superRefinementAppliesToThis() {
      super.get().content = new Object();
      // :: error: (dereference.of.nullable)
      this.get().content.toString();
    }

    void thisRefinementAppliesToSuper() {
      this.get().content = new Object();
      // :: error: (dereference.of.nullable)
      super.get().content.toString();
    }

    void superSatisfiesPrecondition() {
      super.get().content = new Object();
      // :: error: (contracts.precondition)
      this.requiresContent();
    }
  }

  // The override check knows that `FinalOverrider` is final and does not override `get()`, so its
  // `super.get()` is `this.get()`.
  static final class FinalOverrider extends Super {
    @Override
    @RequiresNonNull("super.get().content")
    void requiresContent() {}

    @Override
    @EnsuresNonNull("super.get().content")
    void init() {
      super.get().content = new Object();
    }
  }

  static class EnclosingOverridden extends Super {
    @EnsuresNonNull("super.get().content")
    void initEnclosing() {
      super.get().content = new Object();
    }

    // `InnerOverrider` is final and does not override `get()`, but `EnclosingOverridden.this` is
    // the enclosing instance, not the receiver, so `EnclosingOverridden.this.get()` is not the
    // overridden method's `super.get()`.
    final class InnerOverrider extends EnclosingOverridden {
      @Override
      @EnsuresNonNull("EnclosingOverridden.this.get().content")
      // :: error: (contracts.postcondition.override)
      void initEnclosing() {
        EnclosingOverridden.this.get().content = new Object();
      }
    }
  }

  static class PrivateSuper {
    Box box = new Box();

    @Pure
    private Box getPrivate() {
      return box;
    }

    @EnsuresNonNull("getPrivate().content")
    void initPrivate() {
      getPrivate().content = new Object();
    }
  }

  // `getPrivate()` cannot be overridden, so the callee's `getPrivate()` and
  // `super.getPrivate()` are the same.
  static class PrivateSub extends PrivateSuper {
    void privateMethodPostconditionAppliesToSuper() {
      super.initPrivate();
      super.getPrivate().content.toString();
    }
  }

  // `this.get()` invokes `OverridingFinalSub.get()`, but `super.get()` invokes `Super.get()`.
  static final class OverridingFinalSub extends Super {
    Box box3 = new Box();

    @Override
    @Pure
    Box get() {
      return box3;
    }

    void superDoesNotSatisfyPrecondition() {
      super.get().content = new Object();
      // :: error: (contracts.precondition)
      this.requiresContent();
    }
  }

  // `OverridingFinalOverrider` overrides `get()`, so its `super.get()` is not `this.get()`.
  static final class OverridingFinalOverrider extends Super {
    Box box4 = new Box();

    @Override
    @Pure
    Box get() {
      return box4;
    }

    @Override
    @RequiresNonNull("super.get().content")
    // :: error: (contracts.precondition.override)
    void requiresContent() {}
  }

  // At run time, `this` in `Sub`'s methods can be a `SubSub`, whose `get()` returns a different
  // object than `Super.get()` does.
  static class SubSub extends Sub {
    Box box2 = new Box();

    @Override
    @Pure
    Box get() {
      return box2;
    }
  }
}
