// A call to a `@SideEffectsOnly` method discards the refinement of every expression that might
// denote an object that the call modifies.

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.checkerframework.checker.nonempty.qual.NonEmpty;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import org.checkerframework.framework.qual.DoesNotUnrefineReceiver;

class SideEffectsOnlyAlias {

  @SideEffectsOnly("#1")
  static void clear(List<String> list) {
    list.clear();
  }

  @SafeVarargs
  @SideEffectsOnly("#1[0]")
  static void clearFirst(List<String>... lists) {
    lists[0].clear();
  }

  // This is side-effect-free so that calling it does not discard any refinement.
  @SideEffectFree
  static void requireNonEmpty(@NonEmpty List<String> list) {}

  static void requireNonEmptySet(@NonEmpty Set<String> set) {}

  void argument(List<String> list) {
    if (!list.isEmpty()) {
      clear(list);
      // :: error: [argument]
      requireNonEmpty(list);
    }
  }

  void aliasOfArgument(List<String> list) {
    List<String> alias = list;
    if (!alias.isEmpty()) {
      clear(list);
      // :: error: [argument]
      requireNonEmpty(alias);
    }
  }

  void aliasOfVarargsElement(List<String> list) {
    List<String> alias = list;
    if (!alias.isEmpty()) {
      clearFirst(list);
      // :: error: [argument]
      requireNonEmpty(alias);
    }
    // `new ArrayList<String>()` has no representation as a JavaExpression.
    if (!alias.isEmpty()) {
      clearFirst(list, new ArrayList<String>());
      // :: error: [argument]
      requireNonEmpty(alias);
    }
  }

  // The types `List` and `Set` are unrelated, so `set` is treated as not being an alias of `list`.
  void notAnAlias(List<String> list, Set<String> set) {
    if (!set.isEmpty()) {
      clear(list);
      requireNonEmptySet(set);
    }
  }

  static class KeepingList extends ArrayList<String> {
    @SideEffectsOnly("this")
    @DoesNotUnrefineReceiver("nonempty")
    void keep() {}

    @SideEffectsOnly("this")
    void doNotKeep() {}

    @SafeVarargs
    @SideEffectsOnly("#1[0]")
    @DoesNotUnrefineReceiver("nonempty")
    final void keepElement(List<String>... lists) {}
  }

  // A call that does not unrefine its receiver does not unrefine an alias of the receiver, whether
  // the receiver is written as `this` or as `super`.
  static class KeepingListSubclass extends KeepingList {
    void thisReceiver() {
      List<String> alias = this;
      if (!alias.isEmpty()) {
        this.keep();
        requireNonEmpty(alias);
        this.doNotKeep();
        // :: error: [argument]
        requireNonEmpty(alias);
      }
    }

    void superReceiver() {
      List<String> alias = this;
      if (!alias.isEmpty()) {
        super.keep();
        requireNonEmpty(alias);
        super.doNotKeep();
        // :: error: [argument]
        requireNonEmpty(alias);
      }
    }

    // The varargs element is the receiver.
    void receiverAsVarargsElement() {
      List<String> alias = this;
      if (!alias.isEmpty()) {
        this.keepElement(this);
        requireNonEmpty(alias);
      }
    }

    // The varargs element is not the receiver.
    void otherVarargsElement(List<String> other) {
      List<String> alias = other;
      if (!alias.isEmpty()) {
        this.keepElement(other);
        // :: error: [argument]
        requireNonEmpty(alias);
      }
    }
  }

  static class OuterList extends ArrayList<String> {
    class Parent {
      // The enclosing instance is reached through `this`, so the annotation permits modifying it.
      @SideEffectsOnly("this")
      @DoesNotUnrefineReceiver("nonempty")
      void keep() {
        OuterList.this.clear();
      }
    }

    // A call that does not unrefine its receiver might nonetheless modify the enclosing instance of
    // the receiver.
    class Child extends Parent {
      void thisReceiver() {
        List<String> alias = OuterList.this;
        if (!alias.isEmpty()) {
          this.keep();
          // :: error: [argument]
          requireNonEmpty(alias);
        }
      }

      void implicitReceiver() {
        List<String> alias = OuterList.this;
        if (!alias.isEmpty()) {
          keep();
          // :: error: [argument]
          requireNonEmpty(alias);
        }
      }

      void superReceiver() {
        List<String> alias = OuterList.this;
        if (!alias.isEmpty()) {
          super.keep();
          // :: error: [argument]
          requireNonEmpty(alias);
        }
      }
    }
  }

  // The class `Inner` is both nested in and a subclass of `SelfNestedList`.
  static class SelfNestedList extends ArrayList<String> {
    @SideEffectsOnly("this")
    @DoesNotUnrefineReceiver("nonempty")
    void keep() {}

    @SideEffectsOnly("#1")
    @DoesNotUnrefineReceiver("nonempty")
    void clearArgument(List<String> list) {
      list.clear();
    }

    void thisArgument() {
      List<String> alias = this;
      if (!alias.isEmpty()) {
        this.clearArgument(this);
        requireNonEmpty(alias);
      }
    }

    class Inner extends SelfNestedList {
      void superReceiver() {
        List<String> alias = SelfNestedList.this;
        if (!alias.isEmpty()) {
          super.keep();
          // :: error: [argument]
          requireNonEmpty(alias);
        }
      }

      // The argument is not the receiver.
      void enclosingInstanceArgument() {
        List<String> alias = SelfNestedList.this;
        if (!alias.isEmpty()) {
          this.clearArgument(SelfNestedList.this);
          // :: error: [argument]
          requireNonEmpty(alias);
        }
        if (!alias.isEmpty()) {
          super.clearArgument(SelfNestedList.this);
          // :: error: [argument]
          requireNonEmpty(alias);
        }
      }
    }
  }
}
