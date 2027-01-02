// Test case for assigning an owning field when the right-hand side of the assignment resets the
// field, or resets the same field of a different object.

import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

class ResetFieldInRhs {

  @InheritableMustCall("a")
  static class Foo {
    void a() {}

    @CreatesMustCallFor("this")
    Foo resetAndReturn() {
      return new Foo();
    }

    @CreatesMustCallFor("this")
    int resetAndInt() {
      return 0;
    }
  }

  @InheritableMustCall("b")
  static class Base {
    protected @Owning Foo f;

    @EnsuresCalledMethods(value = "this.f", methods = "a")
    void b() {
      this.f.a();
    }
  }

  static class Sub extends Base {

    static Foo makeFoo(int i, int j) {
      return new Foo();
    }

    @EnsuresCalledMethods(value = "#1", methods = "a")
    static int cleanup(Foo foo) {
      foo.a();
      return 0;
    }

    @CreatesMustCallFor("this")
    void cleanupAfterReset() {
      this.f = makeFoo(this.f.resetAndInt(), cleanup(this.f));
    }

    @CreatesMustCallFor("this")
    void cleanupBeforeReset() {
      // :: error: (required.method.not.called)
      this.f = makeFoo(cleanup(this.f), this.f.resetAndInt());
    }

    @CreatesMustCallFor("this")
    void cleanupBeforeResetThroughCast() {
      // :: error: (required.method.not.called)
      this.f = makeFoo(cleanup(this.f), ((Sub) this).f.resetAndInt());
    }

    @CreatesMustCallFor("this")
    void resetThroughCast() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = ((Sub) this).f.resetAndReturn();
    }

    @CreatesMustCallFor("this")
    void resetThroughSuper() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = super.f.resetAndReturn();
    }

    @CreatesMustCallFor("this")
    void resetThroughImplicitThis() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = f.resetAndReturn();
    }

    // Assigns a new value to `this.f`.
    @CreatesMustCallFor("this")
    Foo refillAndReturn() {
      this.f.a();
      this.f = new Foo();
      return new Foo();
    }

    @CreatesMustCallFor("this")
    void refillInRhs() {
      this.f.a();
      // The call to a() was on the value of `this.f` before refillAndReturn() replaced it.
      // :: error: (required.method.not.called)
      this.f = this.refillAndReturn();
    }

    // Assigns a new value to `this.f`, and satisfies the new value's obligation.
    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this.f", methods = "a")
    Foo refillAndClean() {
      this.f.a();
      this.f = new Foo();
      this.f.a();
      return new Foo();
    }

    @CreatesMustCallFor("this")
    void refillAndCleanInRhs() {
      this.f.a();
      this.f = this.refillAndClean();
    }

    // The postcondition of a side-effect-free method satisfies the obligation, but calls before the
    // invocation do not.

    @SideEffectFree
    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this.f", methods = "a")
    Foo finishAndReturn() {
      this.f.a();
      return null;
    }

    @SideEffectFree
    @CreatesMustCallFor("this")
    Foo resetWithoutPostcondition() {
      return null;
    }

    @SideEffectFree
    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "#1", methods = "a")
    Foo finishArgumentAndReturn(Foo foo) {
      foo.a();
      return null;
    }

    @CreatesMustCallFor("this")
    void finishInRhs() {
      this.f = finishAndReturn();
    }

    @CreatesMustCallFor("this")
    void finishInRhsThroughCast() {
      ((Sub) this).f = this.finishAndReturn();
    }

    @CreatesMustCallFor("this")
    void finishArgumentInRhs() {
      this.f = finishArgumentAndReturn(this.f);
    }

    @CreatesMustCallFor("this")
    void finishCastArgumentInRhs() {
      this.f = finishArgumentAndReturn((Foo) this.f);
    }

    @CreatesMustCallFor("this")
    void finishOtherArgumentInRhs(Foo other) {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = finishArgumentAndReturn(other);
    }

    @CreatesMustCallFor("this")
    void resetWithoutPostconditionInRhs() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = resetWithoutPostcondition();
    }

    // A cast of the right-hand side does not affect what it resets.

    @CreatesMustCallFor("this")
    void resetWithoutPostconditionInCastRhs() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = (Foo) this.resetWithoutPostcondition();
    }

    @CreatesMustCallFor("this")
    void resetWithoutPostconditionInCastRhsAssignThroughCast() {
      this.f.a();
      // :: error: (required.method.not.called)
      ((Sub) this).f = (Foo) this.resetWithoutPostcondition();
    }

    @CreatesMustCallFor("this")
    void finishInCastRhs() {
      this.f = (Foo) this.finishAndReturn();
    }

    @CreatesMustCallFor("this")
    void refillOtherObjectInRhs(@Owning Sub other) {
      this.f.a();
      // The reset affects a different object than the one whose field the assignment overwrites.
      this.f = other.refillAndReturn();
      other.b();
    }

    // Because this method is annotated as @SideEffectFree, only its @CreatesMustCallFor annotation
    // makes a call to it discard the methods called on the field.
    @SideEffectFree
    @CreatesMustCallFor("this.f")
    int resetF() {
      return 0;
    }

    @CreatesMustCallFor("this")
    void nestedReset() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = makeFoo(this.resetF(), 0);
    }

    @CreatesMustCallFor("this")
    void nestedResetThroughCast() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = makeFoo(((Sub) this).resetF(), 0);
    }

    @CreatesMustCallFor("this")
    void nestedResetThroughCastAssignThroughCast() {
      this.f.a();
      // :: error: (required.method.not.called)
      ((Sub) this).f = makeFoo(((Sub) this).resetF(), 0);
    }

    // Resetting an object might assign a new value to a field of the object.

    @SideEffectFree
    @CreatesMustCallFor("this")
    int resetOwnerAndInt() {
      return 0;
    }

    @SideEffectFree
    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this.f", methods = "a")
    int resetOwnerAndFinish() {
      this.f.a();
      return 0;
    }

    @CreatesMustCallFor("this")
    void nestedOwnerReset() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = makeFoo(this.resetOwnerAndInt(), 0);
    }

    @CreatesMustCallFor("this")
    void nestedOwnerResetAssignThroughCast() {
      this.f.a();
      // :: error: (required.method.not.called)
      ((Sub) this).f = makeFoo(this.resetOwnerAndInt(), 0);
    }

    @CreatesMustCallFor("this")
    void ownerResetBeforeAssignment() {
      this.f.a();
      this.resetOwnerAndInt();
      // :: error: (required.method.not.called)
      this.f = new Foo();
    }

    @CreatesMustCallFor("this")
    void cleanupAfterNestedOwnerReset() {
      this.f = makeFoo(this.resetOwnerAndInt(), cleanup(this.f));
    }

    @CreatesMustCallFor("this")
    void nestedOwnerResetWithPostcondition() {
      this.f = makeFoo(this.resetOwnerAndFinish(), 0);
    }

    @CreatesMustCallFor("this")
    void nestedResetOfOtherOwner(@Owning Sub other) {
      this.f.a();
      this.f = makeFoo(other.resetOwnerAndInt(), 0);
      other.b();
    }

    // A @SideEffectsOnly annotation that does not list the field does not prevent the method's
    // @CreatesMustCallFor annotation from making a call discard the methods called on the field.

    int counter;

    @SideEffectsOnly("this.counter")
    @CreatesMustCallFor("this")
    Foo resetWithSideEffectsOnly() {
      return null;
    }

    @SideEffectsOnly("this.counter")
    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this.f", methods = "a")
    Foo finishWithSideEffectsOnly() {
      this.f.a();
      return null;
    }

    @CreatesMustCallFor("this")
    void resetWithSideEffectsOnlyInRhs() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = this.resetWithSideEffectsOnly();
    }

    @CreatesMustCallFor("this")
    void finishWithSideEffectsOnlyInRhs() {
      this.f = this.finishWithSideEffectsOnly();
    }
  }

  // In this class, `SubOfSub.super` denotes the same object as `this`.
  static class SubOfSub extends Sub {
    @CreatesMustCallFor("this")
    void nestedResetThroughQualifiedSuper() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = makeFoo(SubOfSub.super.resetF(), 0);
    }

    @CreatesMustCallFor("this")
    void nestedResetThroughQualifiedSuperAssignThroughCast() {
      this.f.a();
      // :: error: (required.method.not.called)
      ((SubOfSub) this).f = makeFoo(SubOfSub.super.resetF(), 0);
    }

    @CreatesMustCallFor("this")
    void nestedResetThroughQualifiedSuperAssignThroughQualifiedSuper() {
      SubOfSub.super.f.a();
      // :: error: (required.method.not.called)
      SubOfSub.super.f = makeFoo(SubOfSub.super.resetF(), 0);
    }

    @CreatesMustCallFor("this")
    void nestedResetThroughThisAssignThroughQualifiedSuper() {
      SubOfSub.super.f.a();
      // :: error: (required.method.not.called)
      SubOfSub.super.f = makeFoo(this.resetF(), 0);
    }

    @CreatesMustCallFor("this")
    void cleanupAfterResetThroughQualifiedSuper() {
      this.f = makeFoo(SubOfSub.super.resetF(), cleanup(this.f));
    }

    // A postcondition about `this.f` is also about `SubOfSub.super.f`, and vice versa.

    @CreatesMustCallFor("this")
    void refillAndCleanInRhsAssignThroughQualifiedSuper() {
      SubOfSub.super.f.a();
      SubOfSub.super.f = this.refillAndClean();
    }

    @CreatesMustCallFor("this")
    void refillAndCleanThroughSuperInRhsAssignThroughQualifiedSuper() {
      SubOfSub.super.f.a();
      SubOfSub.super.f = super.refillAndClean();
    }

    @CreatesMustCallFor("this")
    void refillAndCleanThroughQualifiedSuperInRhs() {
      this.f.a();
      this.f = SubOfSub.super.refillAndClean();
    }

    @CreatesMustCallFor("this")
    void refillInRhsAssignThroughQualifiedSuper() {
      SubOfSub.super.f.a();
      // :: error: (required.method.not.called)
      SubOfSub.super.f = this.refillAndReturn();
    }

    @CreatesMustCallFor("this")
    void finishInRhsAssignThroughQualifiedSuper() {
      SubOfSub.super.f = this.finishAndReturn();
    }

    @CreatesMustCallFor("this")
    void resetWithoutPostconditionInRhsAssignThroughQualifiedSuper() {
      // This call is before the reset, so it does not satisfy the obligation.
      this.f.a();
      // :: error: (required.method.not.called)
      SubOfSub.super.f = this.resetWithoutPostcondition();
    }
  }

  static class QualifiedOuter extends Sub {
    class QualifiedInner extends Sub {
      // `QualifiedInner.super` and `QualifiedOuter.super` denote different objects.

      void noReset() {
        QualifiedInner.super.f.a();
        QualifiedInner.super.f = null;
      }

      void resetFieldOfOuter() {
        QualifiedInner.super.f.a();
        QualifiedOuter.super.resetF();
        QualifiedInner.super.f = null;
      }

      void resetFieldOfInner() {
        QualifiedInner.super.f.a();
        QualifiedInner.super.resetF();
        // :: error: (required.method.not.called)
        QualifiedInner.super.f = null;
      }
    }
  }

  static class Outer extends Base {
    class Inner extends Base {
      @CreatesMustCallFor("this")
      void resetOuterField() {
        this.f.a();
        // The reset affects a different object than the one that the assignment overwrites.
        this.f = Outer.this.f.resetAndReturn();
      }

      @CreatesMustCallFor("this")
      void resetInnerField() {
        this.f.a();
        // :: error: (required.method.not.called)
        this.f = Inner.this.f.resetAndReturn();
      }

      // Closing the field of the enclosing object does not close the field of `this`.

      @CreatesMustCallFor("this")
      void overwriteInnerAfterClosingOuter() {
        Outer.this.f.a();
        // :: error: (required.method.not.called)
        this.f = new Foo();
      }

      @CreatesMustCallFor("this")
      void overwriteInnerThroughCastAfterClosingOuter() {
        Outer.this.f.a();
        // :: error: (required.method.not.called)
        ((Inner) this).f = new Foo();
      }

      @CreatesMustCallFor("Outer.this")
      void overwriteOuterAfterClosingInner() {
        this.f.a();
        // :: error: (required.method.not.called)
        Outer.this.f = new Foo();
      }

      @CreatesMustCallFor("Outer.this")
      void overwriteOuterAfterClosingOuter() {
        Outer.this.f.a();
        Outer.this.f = new Foo();
      }

      @CreatesMustCallFor("this")
      void overwriteInnerAfterClosingImplicitThis() {
        f.a();
        ((Inner) this).f = new Foo();
      }
    }

    class ResetsOuter extends Base {
      @CreatesMustCallFor("Outer.this.f")
      Foo resetOuterF() {
        return new Foo();
      }

      // Because this method is annotated as @SideEffectFree, only its @CreatesMustCallFor
      // annotation makes a call to it discard the methods called on the field.
      @SideEffectFree
      @CreatesMustCallFor("Outer.this.f")
      int resetOuterFAndInt() {
        return 0;
      }

      void overwriteLocal(@Owning Outer outer) {
        outer.f.a();
        // `outer` might be `Outer.this`.
        // :: error: (required.method.not.called)
        ((Outer) outer).f = this.resetOuterF();
        outer.b();
      }

      void overwriteUnrelatedLocal(@Owning Sub other) {
        other.f.a();
        // `other` cannot be `Outer.this`.
        other.f = this.resetOuterF();
        other.b();
      }

      void overwriteLocalAfterNestedReset(@Owning Outer outer) {
        outer.f.a();
        // `outer` might be `Outer.this`.
        // :: error: (required.method.not.called)
        outer.f = Sub.makeFoo(this.resetOuterFAndInt(), 0);
        outer.b();
      }

      void overwriteLocalThroughCastAfterNestedReset(@Owning Outer outer) {
        outer.f.a();
        // :: error: (required.method.not.called)
        ((Outer) outer).f = Sub.makeFoo(this.resetOuterFAndInt(), 0);
        outer.b();
      }

      void cleanupLocalAfterNestedReset(@Owning Outer outer) {
        outer.f = Sub.makeFoo(this.resetOuterFAndInt(), Sub.cleanup(outer.f));
        outer.b();
      }

      void overwriteUnrelatedLocalAfterNestedReset(@Owning Sub other) {
        other.f.a();
        // `other` cannot be `Outer.this`.
        other.f = Sub.makeFoo(this.resetOuterFAndInt(), 0);
        other.b();
      }
    }

    class InheritsResetsOuter extends ResetsOuter {
      @CreatesMustCallFor("this")
      void replaceField() {
        this.f.a();
        // The reset affects a field of the enclosing object, not of `this`.
        this.f = this.resetOuterF();
      }
    }

    class FinishesOuter extends Base {
      @SideEffectFree
      @CreatesMustCallFor("this")
      @EnsuresCalledMethods(value = "Outer.this.f", methods = "a")
      Foo finishOuter() {
        Outer.this.f.a();
        return null;
      }

      @SideEffectFree
      @EnsuresCalledMethods(value = "Outer.this.f", methods = "a")
      int finishOuterAndInt() {
        Outer.this.f.a();
        return 0;
      }

      // The postcondition is about the field of the enclosing object, not of `this`.

      @CreatesMustCallFor("this")
      void finishOuterInRhs() {
        // :: error: (required.method.not.called)
        this.f = this.finishOuter();
      }

      @CreatesMustCallFor("this")
      void finishOuterBeforeAssignment() {
        this.finishOuterAndInt();
        // :: error: (required.method.not.called)
        this.f = new Foo();
      }

      // The enclosing object of `this` is the same in the caller as in the callee.

      @EnsuresCalledMethods(value = "Outer.this.f", methods = "a")
      int forwardFinishOuter() {
        return this.finishOuterAndInt();
      }

      @EnsuresCalledMethods(value = "Outer.this.f", methods = "a")
      int forwardFinishOuterImplicitThis() {
        return finishOuterAndInt();
      }

      @SideEffectFree
      @EnsuresCalledMethodsIf(expression = "Outer.this.f", result = true, methods = "a")
      boolean finishOuterIf() {
        Outer.this.f.a();
        return true;
      }

      @EnsuresCalledMethodsIf(expression = "Outer.this.f", result = true, methods = "a")
      boolean forwardFinishOuterIf() {
        return this.finishOuterIf();
      }

      @CreatesMustCallFor("Outer.this")
      void finishOuterThenOverwriteOuter() {
        this.finishOuterAndInt();
        Outer.this.f = new Foo();
      }

      @CreatesMustCallFor("Outer.this")
      void finishOuterOfOtherThenOverwriteOuter(FinishesOuter other) {
        other.finishOuterAndInt();
        // The enclosing object of `other` might not be the enclosing object of `this`.
        // :: error: (required.method.not.called)
        Outer.this.f = new Foo();
      }

      @CreatesMustCallFor("this")
      void finishThisThenOuter() {
        this.f.a();
        // The postcondition about the enclosing object's field does not discard the facts about the
        // field of `this`.
        this.finishOuterAndInt();
        this.f = new Foo();
      }

      // Exceptional postconditions about the enclosing object.

      @EnsuresCalledMethodsOnException(value = "Outer.this.f", methods = "a")
      void finishOuterOnException(Exception ex) throws Exception {
        Outer.this.f.a();
        throw ex;
      }

      @EnsuresCalledMethodsOnException(value = "Outer.this.f", methods = "a")
      void forwardFinishOuterOnException(Exception ex) throws Exception {
        this.finishOuterOnException(ex);
      }

      @EnsuresCalledMethodsOnException(value = "Outer.this.f", methods = "a")
      // :: error: (contracts.exceptional.postcondition)
      void finishOuterOfOtherOnException(FinishesOuter other, Exception ex) throws Exception {
        // The enclosing object of `other` might not be the enclosing object of `this`.
        other.finishOuterOnException(ex);
      }
    }

    // This class is both nested in and a subclass of Outer.
    class InnerExtendsOuter extends Outer {
      @CreatesMustCallFor("Outer.this.f")
      Foo resetEnclosingF() {
        return new Foo();
      }

      @CreatesMustCallFor("this")
      void replaceField() {
        this.f.a();
        // The reset affects a field of the enclosing object, not of `this`.
        this.f = this.resetEnclosingF();
      }

      @CreatesMustCallFor("this")
      void replaceFieldImplicitThis() {
        f.a();
        f = resetEnclosingF();
      }

      @CreatesMustCallFor("Outer.this")
      void replaceEnclosingField() {
        Outer.this.f.a();
        // :: error: (required.method.not.called)
        Outer.this.f = this.resetEnclosingF();
      }

      @CreatesMustCallFor("this")
      void replaceFieldOtherReceiver(InnerExtendsOuter other) {
        this.f.a();
        // The enclosing object of `other` might be `this`.
        // :: error: (required.method.not.called)
        this.f = other.resetEnclosingF();
      }
    }

    @CreatesMustCallFor("this")
    void resetThroughInner(ResetsOuter inner) {
      this.f.a();
      // The enclosing object of `inner` might be `this`.
      // :: error: (required.method.not.called)
      this.f = inner.resetOuterF();
    }

    static void resetLocalThroughInner(@Owning Outer outer, ResetsOuter inner) {
      outer.f.a();
      // The enclosing object of `inner` might be `outer`.
      // :: error: (required.method.not.called)
      outer.f = inner.resetOuterF();
      outer.b();
    }

    static void resetLocalThroughInnerAssignThroughCast(@Owning Outer outer, ResetsOuter inner) {
      outer.f.a();
      // :: error: (required.method.not.called)
      ((Outer) outer).f = inner.resetOuterF();
      outer.b();
    }

    static void resetUnrelatedLocalThroughInner(@Owning Sub other, ResetsOuter inner) {
      other.f.a();
      // The enclosing object of `inner` cannot be `other`.
      other.f = inner.resetOuterF();
      other.b();
    }

    @CreatesMustCallFor("this")
    void resetThroughInnerBeforeAssignment(ResetsOuter inner) {
      this.f.a();
      inner.resetOuterFAndInt();
      // :: error: (required.method.not.called)
      this.f = new Foo();
    }

    @CreatesMustCallFor("this")
    void resetThroughCastInnerBeforeAssignment(ResetsOuter inner) {
      this.f.a();
      ((ResetsOuter) inner).resetOuterFAndInt();
      // :: error: (required.method.not.called)
      this.f = new Foo();
    }
  }

  static class Top extends Base {
    // This class is both nested in and a subclass of Top.
    class Middle extends Top {
      class Inner {
        @CreatesMustCallFor("Top.this.f")
        Foo resetTopField() {
          return new Foo();
        }

        @CreatesMustCallFor("Middle.this")
        void replaceMiddleField() {
          Middle.this.f.a();
          // The reset affects a field of `Top.this`, which is not `Middle.this`.
          Middle.this.f = this.resetTopField();
        }

        @CreatesMustCallFor("Top.this")
        void replaceTopField() {
          Top.this.f.a();
          // :: error: (required.method.not.called)
          Top.this.f = this.resetTopField();
        }
      }
    }
  }

  static class OuterSub extends Outer {
    class InnerOfSub extends ResetsOuter {
      @CreatesMustCallFor("OuterSub.this")
      void replaceOuterField() {
        OuterSub.this.f.a();
        // `Outer.this` in the superclass is the same object as `OuterSub.this`.
        // :: error: (required.method.not.called)
        OuterSub.this.f = this.resetOuterF();
      }
    }
  }
}
