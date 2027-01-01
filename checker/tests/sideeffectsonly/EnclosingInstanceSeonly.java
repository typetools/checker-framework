// An enclosing instance is reached through `this`, so `@SideEffectsOnly("this")` permits a method
// of an inner class to modify its enclosing instance.  For example, `remove()` of an iterator
// that is an inner class of a collection inherits `@SideEffectsOnly("this")` from
// `Iterator.remove()`, and it modifies the collection.

import java.util.Collections;
import java.util.Iterator;
import java.util.NoSuchElementException;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class EnclosingInstanceSeonly {

  int size;

  int modificationCount;

  Object[] elements = new Object[10];

  @SideEffectsOnly("this")
  void removeIndex(int index) {
    size--;
  }

  class Itor implements Iterator<Object> {
    int index;

    @Override
    public boolean hasNext() {
      return index < size;
    }

    @Override
    public Object next() {
      if (!hasNext()) {
        throw new NoSuchElementException();
      }
      return elements[index++];
    }

    @Override
    public void remove() {
      index--;
      EnclosingInstanceSeonly.this.removeIndex(index);
      modificationCount++;
      elements[index] = null;
    }

    // An explicit annotation, which does not depend on the annotations of the JDK.
    @SideEffectsOnly("this")
    void removeLast() {
      EnclosingInstanceSeonly owner = EnclosingInstanceSeonly.this;
      owner.size--;
      elements[size] = null;
      modificationCount++;
    }

    @SideEffectFree
    Itor() {}

    // `removeLast` may modify the enclosing instance, which existed before the call, even though
    // its receiver is the object under construction.
    @SideEffectsOnly("this")
    Itor(int i) {
      // :: error: (purity.incorrect.sideeffectsonly)
      removeLast();
      // :: error: (purity.incorrect.sideeffectsonly)
      this.removeLast();
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    Itor(String s) {
      removeLast();
      this.removeLast();
    }
  }

  // A member interface is static, so its `this` has no enclosing instance.
  interface Bumper {
    @SideEffectsOnly("this")
    void bump();
  }

  class Bumping implements Bumper {
    // Inherits `@SideEffectsOnly("this")`, which covers the enclosing instance of a `Bumping`.
    @Override
    public void bump() {
      modificationCount++;
    }

    // `bump` may modify the enclosing instance, even though the interface that declares its
    // annotation has no enclosing instance.
    @SideEffectsOnly("this")
    Bumping() {
      // :: error: (purity.incorrect.sideeffectsonly)
      bump();
    }
  }

  class Child {
    // A caller of a constructor disregards the constructor's modifications of `this`, which is a
    // new object, so `this` does not cover the enclosing instance, which existed before the call.
    @SideEffectsOnly("this")
    Child() {
      EnclosingInstanceSeonly owner = EnclosingInstanceSeonly.this;
      // :: error: (purity.incorrect.sideeffectsonly)
      owner.size++;
      // :: error: (purity.incorrect.sideeffectsonly)
      modificationCount++;
    }

    // A constructor implicitly permits modification of `this`, but not of the enclosing instance.
    @SideEffectsOnly("#1")
    Child(int[] a) {
      // :: error: (purity.incorrect.sideeffectsonly)
      size++;
    }
  }

  class Other {
    int count;

    // `this` is not reached through the enclosing instance.
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    void modifyThis() {
      size++;
      // :: error: (purity.incorrect.sideeffectsonly)
      count++;
    }

    // The enclosing instance is not reached through a field of `this`.
    @SideEffectsOnly("this.count")
    void modifyEnclosing() {
      count++;
      // :: error: (purity.incorrect.sideeffectsonly)
      size++;
    }
  }

  // A method might be annotated with an enclosing instance.  At a call to it, the annotation
  // denotes
  // the enclosing instance of the call's receiver, rather than the receiver.
  class Nested {
    int count;

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    void shrink() {
      size--;
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this.size")
    void shrinkSize() {
      size--;
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    void callWithSameAnnotation() {
      shrink();
      this.shrink();
      shrinkSize();
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this.size")
    void callWithSameFieldAnnotation() {
      shrinkSize();
      // :: error: (purity.incorrect.sideeffectsonly)
      shrink();
    }

    @SideEffectsOnly("this")
    void callPermittingThis() {
      shrink();
      shrinkSize();
    }

    @SideEffectsOnly("this.count")
    void callPermittingOwnField() {
      // :: error: (purity.incorrect.sideeffectsonly)
      shrink();
    }

    // The enclosing instance of another object is reached through that object.
    @SideEffectsOnly("#1")
    void callOnPermittedParameter(Nested other) {
      other.shrink();
      other.shrinkSize();
    }

    // `other` might have a different enclosing instance than `this` does.
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    void callOnParameter(Nested other) {
      // :: error: (purity.incorrect.sideeffectsonly)
      other.shrink();
    }

    // The enclosing instance of a new object is not itself new.  The unqualified `new Nested()`
    // passes `EnclosingInstanceSeonly.this` as the enclosing instance.
    @SideEffectsOnly("#1")
    void callOnNewObject(int[] a) {
      Nested fresh = new Nested();
      // :: error: (purity.incorrect.sideeffectsonly)
      fresh.shrink();
    }

    @SideEffectFree
    Nested() {}

    // A constructor does not implicitly permit modification of the enclosing instance.
    @SideEffectsOnly("this")
    Nested(int i) {
      // :: error: (purity.incorrect.sideeffectsonly)
      shrink();
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    Nested(String s) {
      shrink();
      size--;
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    Nested(String s, int i) {
      this(s);
    }

    @SideEffectsOnly("this")
    Nested(int i, String s) {
      // :: error: (purity.incorrect.sideeffectsonly)
      this(s);
    }

    // A callee that may modify its argument may modify the argument's enclosing instance, which
    // existed before the call even if the argument is the object under construction.
    @SideEffectsOnly("this")
    Nested(long l) {
      // :: error: (purity.incorrect.sideeffectsonly)
      shrinkArgument(this);
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    Nested(double d) {
      shrinkArgument(this);
    }

    // Likewise for a constructor that may modify its argument.  The exemption of the new `Editor`
    // does not extend to the enclosing instance of its argument.
    @SideEffectsOnly("this")
    Nested(char c) {
      // :: error: (purity.incorrect.sideeffectsonly)
      new Editor(this);
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    Nested(float f) {
      new Editor(this);
    }

    class Innermost {
      @SideEffectsOnly("EnclosingInstanceSeonly.this")
      void shrink2() {
        shrink();
      }

      // `Nested` is an immediately enclosing class, so `shrink` is called on `Nested.this`.
      @SideEffectsOnly("Nested.this.count")
      void shrink3() {
        // :: error: (purity.incorrect.sideeffectsonly)
        shrink();
      }
    }
  }

  @SideEffectsOnly("#1")
  static void shrinkArgument(Nested n) {
    n.shrink();
  }

  static class Editor {
    @SideEffectsOnly("#1")
    Editor(Nested n) {
      n.shrink();
    }
  }

  // An effectively final formal parameter denotes the same object when the inner object is created
  // and when it is used, so the enclosing instance of the new object is known at the call.
  @SideEffectsOnly("#1")
  static void removeLastOfNewItor(EnclosingInstanceSeonly owner) {
    Itor itor = owner.new Itor();
    itor.removeLast();
  }

  // `owner` might denote a different object at the call than at the creation.
  @SideEffectsOnly("#1")
  // :: error: (purity.reassigned.sideeffectsonly)
  static void removeLastOfNewItorAfterReassignment(
      EnclosingInstanceSeonly owner, EnclosingInstanceSeonly other) {
    Itor itor = owner.new Itor();
    owner = other;
    // :: error: (purity.unknown.sideeffectsonly)
    itor.removeLast();
  }

  // A callee that may modify the enclosing instance of its receiver, which is a new object,
  // modifies the enclosing instance that the `new` expression passes.
  @SideEffectsOnly("this")
  void callEnclosingPermissionOnNewObject() {
    new Nested().shrink();
    Nested fresh = new Nested();
    fresh.shrink();
  }

  // Every constructor of `SubNested` passes on its own enclosing instance, so the enclosing
  // instance of the `Nested` part of the new object is the one that the `new` expression passes.
  @SideEffectsOnly("this")
  void callEnclosingPermissionOnNewSubclassObject() {
    new SubNested().shrink();
    SubNested fresh = new SubNested();
    fresh.shrink();
  }

  @SideEffectsOnly("#1")
  void callEnclosingPermissionOnNewSubclassObjectNotPermitted(int[] a) {
    // :: error: (purity.incorrect.sideeffectsonly)
    new SubNested().shrink();
    SubNested fresh = new SubNested();
    // :: error: (purity.incorrect.sideeffectsonly)
    fresh.shrink();
  }

  // A callee that may modify a new object may modify the enclosing instance of the object's
  // superclass part, which is the one that the `new` expression passes.
  @SideEffectsOnly("this")
  void callThisPermissionOnNewSubclassObject(EnclosingInstanceSeonly other) {
    new SubToucher().touch();
    SubToucher fresh = new SubToucher();
    fresh.touch();
    new SubSubToucher().touch();
    // :: error: (purity.incorrect.sideeffectsonly)
    other.new SubToucher().touch();
    // :: error: (purity.unknown.sideeffectsonly)
    new ChoosingToucher(other).touch();
    // :: error: (purity.unknown.sideeffectsonly)
    new SubChoosingToucher(other).touch();
  }

  @SideEffectsOnly("#1")
  void callThisPermissionOnNewSubclassObjectNotPermitted(int[] a) {
    // :: error: (purity.incorrect.sideeffectsonly)
    new SubToucher().touch();
    SubToucher fresh = new SubToucher();
    // :: error: (purity.incorrect.sideeffectsonly)
    fresh.touch();
  }

  class Toucher {
    @SideEffectFree
    Toucher() {}

    @SideEffectsOnly("this")
    void touch() {
      size--;
    }
  }

  class SubToucher extends Toucher {
    @SideEffectFree
    SubToucher() {}
  }

  class SubSubToucher extends SubToucher {
    @SideEffectFree
    SubSubToucher() {}
  }

  // The enclosing instance of the `Toucher` part is `owner`.
  class ChoosingToucher extends Toucher {
    @SideEffectFree
    ChoosingToucher(EnclosingInstanceSeonly owner) {
      owner.super();
    }
  }

  class SubChoosingToucher extends ChoosingToucher {
    @SideEffectFree
    SubChoosingToucher(EnclosingInstanceSeonly owner) {
      super(owner);
    }
  }

  @SideEffectsOnly("#1")
  static void callEnclosingPermissionOnNewQualifiedSubclassObject(
      EnclosingInstanceSeonly owner, EnclosingInstanceSeonly other) {
    owner.new SubNested().shrink();
    // :: error: (purity.incorrect.sideeffectsonly)
    other.new SubNested().shrink();
  }

  // A constructor of `ChoosesEnclosing` chooses the enclosing instance of its `Nested` part.
  class ChoosesEnclosing extends Nested {
    @SideEffectFree
    ChoosesEnclosing(EnclosingInstanceSeonly owner) {
      owner.super();
    }
  }

  @SideEffectsOnly("this")
  void callEnclosingPermissionOnChosenEnclosing(EnclosingInstanceSeonly other) {
    ChoosesEnclosing fresh = new ChoosesEnclosing(other);
    // :: error: (purity.unknown.sideeffectsonly)
    fresh.shrink();
  }

  @SideEffectsOnly("#1")
  void callEnclosingPermissionOnNewObjectNotPermitted(int[] a) {
    // :: error: (purity.incorrect.sideeffectsonly)
    new Nested().shrink();
  }

  @SideEffectsOnly("#1")
  static void callEnclosingPermissionOnNewQualifiedObject(EnclosingInstanceSeonly owner) {
    owner.new Nested().shrink();
  }

  // An index that is not a JavaExpression does not make the array element a new object.
  @SideEffectsOnly("#1")
  void callOnArrayElement(Nested[] a, long i) {
    a[(int) i].shrink();
  }

  @SideEffectsOnly("this")
  void callOnArrayElementNotPermitted(Nested[] a, long i) {
    // :: error: (purity.incorrect.sideeffectsonly)
    a[(int) i].shrink();
  }

  // The unqualified `new Nested("")` passes `this` as the enclosing instance.
  @SideEffectsOnly("this")
  void createPermitted() {
    new Nested("");
  }

  @SideEffectsOnly("#1")
  void createNotPermitted(int[] a) {
    // :: error: (purity.incorrect.sideeffectsonly)
    new Nested("");
  }

  @SideEffectsOnly("#1")
  void createQualified(EnclosingInstanceSeonly other) {
    other.new Nested("");
    // :: error: (purity.incorrect.sideeffectsonly)
    this.new Nested("");
  }

  // Every constructor passes this class's own enclosing instance to `Nested`, so the enclosing
  // instance of the `Nested` part is `EnclosingInstanceSeonly.this`.
  class SubNested extends Nested {
    @SideEffectsOnly("this")
    void callInherited() {
      shrink();
      super.shrink();
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    void callInheritedPermittingEnclosing() {
      shrink();
      super.shrink();
    }

    @SideEffectFree
    SubNested() {}

    // An unqualified `super(...)` passes `EnclosingInstanceSeonly.this` as the enclosing instance
    // of the `Nested` part of the new object.
    @SideEffectsOnly("this")
    SubNested(int i) {
      // :: error: (purity.incorrect.sideeffectsonly)
      super("");
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    SubNested(String s) {
      super(s);
    }
  }

  class Shrinker {
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    Shrinker() {
      size--;
    }
  }

  // The superclass constructor invocation that the compiler inserts passes
  // `EnclosingInstanceSeonly.this` as the enclosing instance of the `Shrinker` part.
  class SubShrinker extends Shrinker {
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    SubShrinker() {}

    @SideEffectsOnly("this")
    // :: error: (purity.incorrect.sideeffectsonly)
    SubShrinker(int i) {}
  }

  // A qualified superclass constructor invocation passes its qualifier as the enclosing instance of
  // the `Nested` part of the new object.
  static class QualifiedSuper extends Nested {
    @SideEffectsOnly("#1")
    QualifiedSuper(EnclosingInstanceSeonly owner) {
      owner.super("");
    }

    @SideEffectsOnly("#1")
    QualifiedSuper(EnclosingInstanceSeonly owner, EnclosingInstanceSeonly other) {
      // :: error: (purity.incorrect.sideeffectsonly)
      other.super("");
    }
  }

  static class Host {
    class Owner {
      @SideEffectFree
      Owner() {}

      class Parent {
        @SideEffectsOnly("this")
        Parent() {}
      }
    }
  }

  // The `this` of `Parent()` is the object under construction, not the qualifier, which is a new
  // `Owner`, nor the qualifier's enclosing instance `host`.
  static class SuperWithNewQualifier extends Host.Owner.Parent {
    @SideEffectsOnly("#2")
    SuperWithNewQualifier(Host host, int[] a) {
      (host.new Owner()).super();
    }
  }

  class Mid {
    class MidParent {
      @SideEffectsOnly("EnclosingInstanceSeonly.this")
      MidParent() {
        size++;
      }
    }

    // The unqualified `super()` passes `Mid.this` as the enclosing instance of the `MidParent`
    // part of the new object, so the enclosing instance of that is `EnclosingInstanceSeonly.this`.
    class MidChild extends MidParent {
      @SideEffectsOnly("EnclosingInstanceSeonly.this")
      MidChild() {
        super();
      }

      @SideEffectsOnly("this")
      MidChild(int i) {
        // :: error: (purity.incorrect.sideeffectsonly)
        super();
      }

      // The enclosing instance of `other` might not be `EnclosingInstanceSeonly.this`.
      @SideEffectsOnly("EnclosingInstanceSeonly.this")
      MidChild(Mid other) {
        // :: error: (purity.unknown.sideeffectsonly)
        other.super();
      }
    }
  }

  // A local class that is declared in an instance method has an enclosing instance, which existed
  // before a call to the local class's constructor.
  void declareLocalClass() {
    class Local {
      @SideEffectsOnly("this")
      void grow() {
        EnclosingInstanceSeonly.this.size++;
      }

      @SideEffectsOnly("this")
      Local() {
        // :: error: (purity.incorrect.sideeffectsonly)
        grow();
        // :: error: (purity.incorrect.sideeffectsonly)
        this.grow();
      }
    }
  }

  // The method that runs is that of the object under construction, so the enclosing instance of
  // that object's class is checked, even though the callee inherits its annotation from `Bumper`,
  // which has no enclosing instance.
  class InterfaceBumper implements Bumper {
    @Override
    public void bump() {
      size++;
    }

    @SideEffectsOnly("this")
    InterfaceBumper() {
      // :: error: (purity.incorrect.sideeffectsonly)
      bump();
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    InterfaceBumper(int i) {
      bump();
    }
  }

  class Parent {
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    void edit() {
      size++;
    }
  }

  // `this` is not `EnclosingInstanceSeonly.this`, so an override that permits only `this` permits
  // something that the overridden method does not.
  class ChildPermittingThis extends Parent {
    int own;

    @Override
    @SideEffectsOnly("this")
    // :: error: (purity.sideeffectsonly.overriding)
    void edit() {
      own++;
    }
  }

  class ChildPermittingEnclosing extends Parent {
    @Override
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    void edit() {
      size++;
    }
  }

  // The inherited annotation names the enclosing instance of the `Parent` part of the object, which
  // is `other`.  It does not permit modification of this class's own enclosing instance.
  class ChildWithOtherOwner extends Parent {
    ChildWithOtherOwner(EnclosingInstanceSeonly other) {
      other.super();
    }

    @Override
    void edit() {
      // :: error: (purity.incorrect.sideeffectsonly)
      size++;
    }
  }

  // Likewise if only one of the constructors passes a different enclosing instance.
  class AnnotatedChildWithOtherOwner extends Parent {
    AnnotatedChildWithOtherOwner() {}

    AnnotatedChildWithOtherOwner(EnclosingInstanceSeonly other) {
      other.super();
    }

    @Override
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    // :: error: (purity.sideeffectsonly.overriding)
    void edit() {
      size++;
    }
  }

  // Every constructor passes this class's own enclosing instance to `Parent`.
  class ChildWithSameOwner extends Parent {
    ChildWithSameOwner() {}

    ChildWithSameOwner(int i) {
      this();
    }

    ChildWithSameOwner(String s) {
      EnclosingInstanceSeonly.this.super();
    }

    @Override
    void edit() {
      size++;
    }
  }

  // A cast does not change which object the qualifier denotes.
  class ChildWithCastSameOwner extends Parent {
    ChildWithCastSameOwner() {
      ((EnclosingInstanceSeonly) EnclosingInstanceSeonly.this).super();
    }

    @Override
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    void edit() {
      size++;
    }
  }

  class ChildWithCastOtherOwner extends Parent {
    ChildWithCastOtherOwner(Object other) {
      ((EnclosingInstanceSeonly) other).super();
    }

    @Override
    void edit() {
      // :: error: (purity.incorrect.sideeffectsonly)
      size++;
    }
  }

  // `super.edit()` modifies the enclosing instance of the `Parent` part of the object, which is
  // what
  // the inherited annotation names, even though this class's own enclosing instance might differ.
  class ChildCallingSuper extends Parent {
    ChildCallingSuper(EnclosingInstanceSeonly other) {
      other.super();
    }

    @Override
    void edit() {
      super.edit();
    }

    // The enclosing instance of the `Parent` part is reached through `this`.
    @SideEffectsOnly("this")
    void editPermittingThis() {
      super.edit();
    }

    // The enclosing instance of the `Parent` part might not be `EnclosingInstanceSeonly.this`.
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    void editPermittingEnclosing() {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.edit();
    }
  }

  // The enclosing instance of the `Parent` part of an object is the same whichever subclass's code
  // refers to it.
  class GrandchildCallingSuper extends ChildCallingSuper {
    GrandchildCallingSuper(EnclosingInstanceSeonly other) {
      super(other);
    }

    @Override
    void edit() {
      super.edit();
    }
  }

  class ParentToEdit {
    @SideEffectFree
    ParentToEdit() {}

    @SideEffectsOnly("this")
    void editThis() {
      size++;
    }
  }

  @SideEffectsOnly("#1")
  static void editArgument(ParentToEdit p) {
    p.editThis();
  }

  // The superclass constructor invocation determines the enclosing instance of the `ParentToEdit`
  // part of the object under construction, which `editArgument` and `editThis` may modify.
  class ChildToEdit extends ParentToEdit {
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    ChildToEdit() {
      editArgument(this);
      editThis();
    }

    @SideEffectsOnly("this")
    ChildToEdit(int i) {
      // :: error: (purity.incorrect.sideeffectsonly)
      editArgument(this);
      // :: error: (purity.incorrect.sideeffectsonly)
      editThis();
    }

    @SideEffectsOnly({"EnclosingInstanceSeonly.this", "#1"})
    ChildToEdit(EnclosingInstanceSeonly other) {
      other.super();
      editArgument(this);
      editThis();
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    ChildToEdit(EnclosingInstanceSeonly other, int i) {
      other.super();
      // :: error: (purity.incorrect.sideeffectsonly)
      editArgument(this);
      // :: error: (purity.incorrect.sideeffectsonly)
      editThis();
    }

    // The constructor to which this one delegates determines the enclosing instance.
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    ChildToEdit(String s) {
      this();
      // :: error: (purity.unknown.sideeffectsonly)
      editArgument(this);
      // :: error: (purity.unknown.sideeffectsonly)
      editThis();
    }
  }

  // The enclosing instance of the anonymous class is `this`, but that of its `Parent` part is
  // `other`.
  void declareAnonymousClass(EnclosingInstanceSeonly other) {
    other.new Parent() {
      @Override
      void edit() {
        super.edit();
      }

      @SideEffectsOnly("EnclosingInstanceSeonly.this")
      void editPermittingEnclosing() {
        // :: error: (purity.incorrect.sideeffectsonly)
        super.edit();
      }
    };
  }

  static class Hooked {
    @SideEffectFree
    Hooked() {}

    @SideEffectsOnly("this")
    void run() {
      hook();
    }

    @SideEffectsOnly("this")
    void hook() {}
  }

  // `super.run()` calls the override of `hook()`, which modifies the enclosing instance, even
  // though `Hooked` has no enclosing instance.
  class HookOverrider extends Hooked {
    @SideEffectsOnly("this")
    HookOverrider() {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.run();
    }

    @Override
    void hook() {
      size++;
    }
  }

  // A local class that is declared in a static method has no enclosing instance.
  static void declareLocalClassInStaticMethod() {
    class StaticLocal {
      int count;

      @SideEffectsOnly("this")
      void grow() {
        count++;
      }

      @SideEffectsOnly("this")
      StaticLocal() {
        grow();
        this.grow();
      }
    }
  }

  // The implicit call to `iterator()` may modify the enclosing instance, as an explicit call may.
  class Bag implements Iterable<Object> {
    @Override
    @SideEffectsOnly("this")
    public Iterator<Object> iterator() {
      EnclosingInstanceSeonly.this.size++;
      return Collections.<Object>emptyList().iterator();
    }

    @SideEffectsOnly("this")
    Bag() {
      // :: error: (purity.incorrect.sideeffectsonly)
      for (Object o : this) {}
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    Bag(int i) {
      for (Object o : this) {}
    }
  }

  // The implicit call to `iterator()` on a new object may modify the object's enclosing instance,
  // which existed before the call.
  @SideEffectsOnly("#1")
  void loopOverNewBag(int[] a) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : new Bag()) {}
  }

  @SideEffectsOnly("this")
  void loopOverNewBagPermitted() {
    for (Object o : new Bag()) {}
  }

  class EnclosingBag implements Iterable<Object> {
    @SideEffectFree
    EnclosingBag() {}

    @Override
    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    public Iterator<Object> iterator() {
      size++;
      return Collections.<Object>emptyList().iterator();
    }
  }

  // The implicit call to `iterator()`, whose annotation names the enclosing instance, modifies the
  // enclosing instance that the `new` expression passes.
  @SideEffectsOnly("this")
  void loopOverNewEnclosingBag() {
    for (Object o : new EnclosingBag()) {}
    EnclosingBag bag = new EnclosingBag();
    for (Object o : bag) {}
  }

  @SideEffectsOnly("#1")
  void loopOverNewEnclosingBagNotPermitted(int[] a) {
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : new EnclosingBag()) {}
  }

  class OwnIterable implements Iterable<Object> {
    @SideEffectFree
    OwnIterable() {}

    @Override
    @SideEffectFree
    public OwnItor iterator() {
      return new OwnItor();
    }
  }

  class OwnItor implements Iterator<Object> {
    @SideEffectFree
    OwnItor() {}

    @Override
    @Pure
    public boolean hasNext() {
      return false;
    }

    @Override
    @SideEffectsOnly("this")
    public Object next() {
      size++;
      return elements[0];
    }
  }

  // The iterator is an `OwnItor`, whose enclosing instance `next()` may modify.  Which object that
  // is cannot be written here.
  @SideEffectsOnly("#1")
  static void loopOverOwnIterable(OwnIterable iterable) {
    // :: error: (purity.unknown.sideeffectsonly)
    for (Object o : iterable) {}
  }

  class Grower {
    @SideEffectFree
    Grower() {}

    @SideEffectsOnly("this")
    void grow() {
      size++;
    }
  }

  // A call on a new object may modify the object's enclosing instance, which existed before the
  // call.
  @SideEffectsOnly("#1")
  void callOnNewInner(int[] a) {
    // :: error: (purity.incorrect.sideeffectsonly)
    new Grower().grow();
    Grower g = new Grower();
    // :: error: (purity.incorrect.sideeffectsonly)
    g.grow();
  }

  @SideEffectsOnly("this")
  void callOnNewInnerPermitted() {
    new Grower().grow();
    Grower g = new Grower();
    g.grow();
  }

  static class Box {
    int n;

    @SideEffectFree
    Box() {}

    class InBox {
      @SideEffectsOnly("Box.this")
      InBox() {
        n++;
      }
    }
  }

  // The enclosing instance that `new Box()` creates is new too, so no caller can observe a
  // modification of it.
  @SideEffectsOnly("#1")
  static void createWithNewEnclosingInstance(int[] a) {
    (new Box()).new InBox();
  }

  @SideEffectsOnly("#1")
  static void createWithExistingEnclosingInstance(int[] a, Box box) {
    // :: error: (purity.incorrect.sideeffectsonly)
    box.new InBox();
  }

  class Middle {
    @SideEffectFree
    Middle() {}

    @SideEffectsOnly("this")
    void bump() {
      size++;
    }

    class InMiddle {
      @SideEffectFree
      InMiddle() {}

      @SideEffectsOnly("Middle.this")
      InMiddle(int i) {
        bump();
      }

      @SideEffectsOnly("Middle.this")
      void edit() {
        bump();
      }

      int own;

      // A farther enclosing instance is reached through a nearer one, as in the body of `bump`.
      @SideEffectsOnly("Middle.this")
      void editDirectly() {
        EnclosingInstanceSeonly.this.size++;
        size++;
        EnclosingInstanceSeonly.this.removeIndex(0);
        middleCount++;
        // :: error: (purity.incorrect.sideeffectsonly)
        own++;
      }

      // The permitted enclosing instance is not the object under construction.
      @SideEffectsOnly("Middle.this")
      InMiddle(String s) {
        size++;
      }

      // A nearer enclosing instance is not reached through a farther one.
      @SideEffectsOnly("EnclosingInstanceSeonly.this")
      void editFarther() {
        size++;
        // :: error: (purity.incorrect.sideeffectsonly)
        middleCount++;
      }

      // The farther enclosing instance is not reached through a field of the nearer one.
      @SideEffectsOnly("Middle.this.middleCount")
      void editField() {
        middleCount++;
        // :: error: (purity.incorrect.sideeffectsonly)
        size++;
      }
    }

    int middleCount;
  }

  // The new `Middle` is not visible to a caller, but its enclosing instance existed before the
  // call.
  @SideEffectsOnly("#1")
  void callWithNewMiddle(int[] a) {
    // :: error: (purity.incorrect.sideeffectsonly)
    (new Middle()).new InMiddle().edit();
    // :: error: (purity.incorrect.sideeffectsonly)
    (new Middle()).new InMiddle(0);
  }

  @SideEffectsOnly("this")
  void callWithNewMiddlePermitted() {
    (new Middle()).new InMiddle().edit();
    (new Middle()).new InMiddle(0);
  }

  // The enclosing instance of the new `LocalMiddle` existed before the call.
  @SideEffectsOnly("#1")
  void callWithNewLocalMiddle(int[] a) {
    class LocalMiddle extends Middle {
      @SideEffectFree
      LocalMiddle() {}
    }
    Middle.InMiddle in = (new LocalMiddle()).new InMiddle();
    // :: error: (purity.incorrect.sideeffectsonly)
    in.edit();
  }

  // The qualifier of a superclass constructor invocation is the enclosing instance of the
  // superclass part.  If the qualifier is a new object, then no caller can observe a modification
  // of it.
  static class SuperWithNewBox extends Box.InBox {
    @SideEffectsOnly("this")
    SuperWithNewBox() {
      (new Box()).super();
    }

    @SideEffectsOnly("this")
    SuperWithNewBox(Box box) {
      // :: error: (purity.incorrect.sideeffectsonly)
      box.super();
    }
  }

  static class ArrayOwner {
    int[] contents;

    @SideEffectsOnly("this")
    ArrayOwner(int[] contents) {
      this.contents = contents;
    }

    class ArrayPart {
      @SideEffectsOnly("ArrayOwner.this")
      ArrayPart() {
        contents[0]++;
      }
    }
  }

  // The new qualifier might hold an object that existed before the call.
  static class SuperWithNewArrayOwner extends ArrayOwner.ArrayPart {
    @SideEffectsOnly("this")
    SuperWithNewArrayOwner(int[] a) {
      // :: error: (purity.incorrect.sideeffectsonly)
      (new ArrayOwner(a)).super();
    }

    @SideEffectsOnly("#1")
    SuperWithNewArrayOwner(int[] a, int unused) {
      (new ArrayOwner(a)).super();
    }

    @SideEffectsOnly("this")
    SuperWithNewArrayOwner() {
      (new ArrayOwner(new int[1])).super();
    }
  }

  // The enclosing instance of the new qualifier existed before the call.
  static class SuperWithNewMiddle extends Middle.InMiddle {
    @SideEffectsOnly("#1")
    SuperWithNewMiddle(EnclosingInstanceSeonly owner) {
      (owner.new Middle()).super(0);
    }

    @SideEffectsOnly("this")
    SuperWithNewMiddle(EnclosingInstanceSeonly owner, int i) {
      // :: error: (purity.incorrect.sideeffectsonly)
      (owner.new Middle()).super(0);
    }
  }

  static class PartOwner {
    int m;

    @SideEffectFree
    PartOwner() {}

    class Part {
      @SideEffectFree
      Part() {}

      @SideEffectsOnly("PartOwner.this")
      void bump() {
        m++;
      }
    }

    class InnerDerivedOwner extends PartOwner {
      class InnerSubPart extends Part {
        @SideEffectFree
        InnerSubPart() {}
      }

      // The enclosing instance of the `Part` part is `this`, not `PartOwner.this`.
      @SideEffectsOnly("PartOwner.this")
      void bumpNewSubPartNotPermitted() {
        // :: error: (purity.incorrect.sideeffectsonly)
        new InnerSubPart().bump();
      }

      @SideEffectsOnly("this.m")
      void bumpNewSubPartOnlyFieldPermitted() {
        // :: error: (purity.incorrect.sideeffectsonly)
        new InnerSubPart().bump();
      }
    }
  }

  // The unqualified `super()` in `SubPart()` passes `DerivedOwner.this` as the enclosing instance
  // of the `Part` part, which is what `Part` calls `PartOwner.this`.
  static class DerivedOwner extends PartOwner {
    class SubPart extends Part {
      @SideEffectFree
      SubPart() {}
    }

    @SideEffectsOnly("this")
    void bumpNewSubPart() {
      new SubPart().bump();
      SubPart fresh = new SubPart();
      fresh.bump();
    }

    @SideEffectsOnly("#1")
    void bumpNewSubPartNotPermitted(int[] a) {
      // :: error: (purity.incorrect.sideeffectsonly)
      new SubPart().bump();
    }

    // The inherited annotation names `PartOwner.this`, which is `DerivedOwner.this` here.
    class OverridingPart extends Part {
      @Override
      void bump() {
        m++;
        DerivedOwner.this.m++;
      }
    }

    class AnnotatedOverridingPart extends Part {
      @Override
      @SideEffectsOnly("DerivedOwner.this")
      void bump() {
        super.bump();
      }
    }

    // The enclosing instance of the `Part` part is `other`, not `DerivedOwner.this`.
    class OverridingPartWithOtherOwner extends Part {
      OverridingPartWithOtherOwner(PartOwner other) {
        other.super();
      }

      @Override
      void bump() {
        // :: error: (purity.incorrect.sideeffectsonly)
        m++;
      }
    }
  }

  @SideEffectsOnly("#1")
  static void bumpNewQualifiedSubPart(DerivedOwner owner, DerivedOwner other) {
    owner.new SubPart().bump();
    // :: error: (purity.incorrect.sideeffectsonly)
    other.new SubPart().bump();
  }

  interface ModifyingIterable extends Iterable<Object> {
    @Override
    @SideEffectsOnly("this")
    Iterator<Object> iterator();
  }

  static class PlainIterable implements ModifyingIterable {
    @SideEffectFree
    PlainIterable() {}

    @Override
    public Iterator<Object> iterator() {
      return Collections.<Object>emptyList().iterator();
    }
  }

  class InnerIterable implements ModifyingIterable {
    @SideEffectFree
    InnerIterable() {}

    @Override
    public Iterator<Object> iterator() {
      size++;
      return Collections.<Object>emptyList().iterator();
    }
  }

  // The loop calls `iterator()` before the first iteration, so the assignment does not reach the
  // call.
  // TODO: The first error is a false positive, as in `callBeforeReassignment`.
  @SideEffectsOnly("#1")
  static void reassignIterableInLoopBody(int[] a, EnclosingInstanceSeonly other) {
    ModifyingIterable iterable = new PlainIterable();
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : iterable) {
      iterable = other.new InnerIterable();
    }
    // :: error: (purity.incorrect.sideeffectsonly)
    for (Object o : iterable) {}
  }

  // The assignment reaches the call to `iterator()` in the next iteration of the outer loop.
  @SideEffectsOnly("#1")
  static void reassignIterableInNestedLoopBody(int[] a, EnclosingInstanceSeonly other) {
    ModifyingIterable iterable = new PlainIterable();
    for (int i = 0; i < 2; i++) {
      // :: error: (purity.incorrect.sideeffectsonly)
      for (Object o : iterable) {
        iterable = other.new InnerIterable();
      }
    }
  }

  static class PlainBumper implements Bumper {
    @SideEffectFree
    PlainBumper() {}

    @Override
    public void bump() {}
  }

  class InnerBumper implements Bumper {
    @SideEffectFree
    InnerBumper() {}

    @Override
    public void bump() {
      size++;
    }
  }

  // An assignment that cannot reach a call does not affect which enclosing instances the call may
  // modify.
  // TODO: The first error is a false positive.  The analysis of the contents of a local variable's
  // object is flow-insensitive, so at both calls it treats `b`'s object as holding `other`.
  @SideEffectsOnly("#1")
  static void callBeforeReassignment(int[] a, EnclosingInstanceSeonly other) {
    Bumper b = new PlainBumper();
    // :: error: (purity.incorrect.sideeffectsonly)
    b.bump();
    b = other.new InnerBumper();
    // :: error: (purity.incorrect.sideeffectsonly)
    b.bump();
  }

  // The assignment reaches the call in the next iteration.
  @SideEffectsOnly("#1")
  static void callBeforeReassignmentInLoop(int[] a, EnclosingInstanceSeonly other) {
    Bumper b = new PlainBumper();
    for (int i = 0; i < 2; i++) {
      // :: error: (purity.incorrect.sideeffectsonly)
      b.bump();
      b = other.new InnerBumper();
    }
  }

  // Each iteration has its own variable, so the assignment does not reach the call.
  // TODO: The error is a false positive, as in `callBeforeReassignment`.
  @SideEffectsOnly("#1")
  static void callBeforeReassignmentOfVariableInLoop(int[] a, EnclosingInstanceSeonly other) {
    for (int i = 0; i < 2; i++) {
      Bumper b = new PlainBumper();
      // :: error: (purity.incorrect.sideeffectsonly)
      b.bump();
      b = other.new InnerBumper();
    }
  }

  // Each iteration has its own `c`, but the assignment to `b` reaches the call, through `c`, in the
  // next iteration.
  @SideEffectsOnly("#1")
  static void callOnCopyBeforeReassignmentInLoop(
      EnclosingInstanceSeonly owner, EnclosingInstanceSeonly other) {
    Nested b = owner.new Nested();
    for (int i = 0; i < 2; i++) {
      Nested c = b;
      // :: error: (purity.incorrect.sideeffectsonly)
      c.shrink();
      b = other.new Nested();
    }
  }

  // The second assignment always overwrites the first one before each call.
  // TODO: The errors are false positives, as in `callBeforeReassignment`.
  @SideEffectsOnly("#1")
  static void callAfterOverwriting(int[] a, EnclosingInstanceSeonly other) {
    Bumper b = other.new InnerBumper();
    b = new PlainBumper();
    // :: error: (purity.incorrect.sideeffectsonly)
    b.bump();
    if (a.length > 0) {
      // :: error: (purity.incorrect.sideeffectsonly)
      b.bump();
    }
  }

  // Each iteration overwrites the value that the previous iteration assigned.
  // TODO: The error is a false positive, as in `callBeforeReassignment`.
  @SideEffectsOnly("#1")
  static void callAfterOverwritingInLoop(int[] a, EnclosingInstanceSeonly other) {
    Bumper b = other.new InnerBumper();
    for (int i = 0; i < 2; i++) {
      b = new PlainBumper();
      // :: error: (purity.incorrect.sideeffectsonly)
      b.bump();
      b = other.new InnerBumper();
    }
  }

  // The assignment in the loop reaches the call in the next iteration.
  @SideEffectsOnly("#1")
  static void callInLoopAfterOverwriting(int[] a, EnclosingInstanceSeonly other) {
    Bumper b = new PlainBumper();
    b = new PlainBumper();
    for (int i = 0; i < 2; i++) {
      // :: error: (purity.incorrect.sideeffectsonly)
      b.bump();
      b = other.new InnerBumper();
    }
  }

  // The second assignment might not be executed, so the first one might reach the call.
  @SideEffectsOnly("#1")
  static void callAfterConditionalOverwriting(int[] a, EnclosingInstanceSeonly other) {
    Bumper b = other.new InnerBumper();
    if (a.length > 0) {
      b = new PlainBumper();
    }
    // :: error: (purity.incorrect.sideeffectsonly)
    b.bump();
  }

  EnclosingInstanceSeonly ownerField;

  // The enclosing instance of the overwritten object cannot be written at the call, but the call
  // does not modify it.
  @SideEffectsOnly("this")
  void callAfterOverwritingUnnameable() {
    Grower g = ownerField.new Grower();
    g = new Grower();
    g.grow();
  }

  @SideEffectsOnly("this")
  void callAfterOverwritingWithUnnameable() {
    Grower g = new Grower();
    g = ownerField.new Grower();
    // :: error: (purity.unknown.sideeffectsonly)
    g.grow();
  }

  // The assignment `c = b` does not overwrite the value that was previously assigned to `b`.
  @SideEffectsOnly("this")
  void callAfterOverwritingWithCopyOfUnnameable() {
    Grower b = ownerField.new Grower();
    Grower c = new Grower();
    c = b;
    // :: error: (purity.unknown.sideeffectsonly)
    c.grow();
  }

  // The second assignment might retain the value that was previously assigned to `g`.
  @SideEffectsOnly("this")
  void callAfterPossiblyRetainingUnnameable(boolean flag) {
    Grower g = ownerField.new Grower();
    g = flag ? g : new Grower();
    // :: error: (purity.unknown.sideeffectsonly)
    g.grow();
  }

  class ArgumentGrower {
    @SideEffectFree
    ArgumentGrower() {}

    @SideEffectsOnly("this")
    void growIgnoring(ArgumentGrower ignored) {
      size++;
    }

    @SideEffectsOnly("EnclosingInstanceSeonly.this")
    void growOuterIgnoring(ArgumentGrower ignored) {
      size++;
    }
  }

  @SideEffectsOnly("#1")
  static void growFirst(ArgumentGrower g, ArgumentGrower ignored) {
    g.growIgnoring(ignored);
  }

  @SideEffectsOnly("#2")
  static void growSecond(ArgumentGrower ignored, ArgumentGrower g) {
    g.growIgnoring(ignored);
  }

  // The receiver and each argument are evaluated before an assignment in a later argument.
  // TODO: The errors are false positives, as in `callBeforeReassignment`.
  @SideEffectsOnly("this")
  void reassignmentInLaterArgument(EnclosingInstanceSeonly other) {
    ArgumentGrower g1 = new ArgumentGrower();
    // :: error: (purity.incorrect.sideeffectsonly)
    g1.growIgnoring(g1 = other.new ArgumentGrower());
    ArgumentGrower g2 = new ArgumentGrower();
    g2.growOuterIgnoring(g2 = other.new ArgumentGrower());
    ArgumentGrower g3 = new ArgumentGrower();
    // :: error: (purity.incorrect.sideeffectsonly)
    growFirst(g3, g3 = other.new ArgumentGrower());
  }

  @SideEffectsOnly("this")
  void reassignmentInEarlierArgument(EnclosingInstanceSeonly other) {
    ArgumentGrower g = new ArgumentGrower();
    // :: error: (purity.incorrect.sideeffectsonly)
    growSecond(g = other.new ArgumentGrower(), g);
  }

  // The assignment reaches the receiver in the next iteration.
  @SideEffectsOnly("this")
  void reassignmentInLaterArgumentInLoop(EnclosingInstanceSeonly other) {
    ArgumentGrower g = new ArgumentGrower();
    for (int i = 0; i < 2; i++) {
      // :: error: (purity.incorrect.sideeffectsonly)
      g.growIgnoring(g = other.new ArgumentGrower());
    }
  }

  static class Counter {
    int n;

    @SideEffectsOnly("this")
    void bump() {
      n++;
    }
  }

  // An unqualified field that an enclosing class inherits is a field of that class's instance,
  // even within a local class.
  static class CountingOuter extends Counter {
    int other;

    void declareLocalClass() {
      class LocalWriter {
        @SideEffectsOnly("CountingOuter.this.n")
        void write() {
          n++;
        }

        @SideEffectsOnly("CountingOuter.this.other")
        void writeNotPermitted() {
          // :: error: (purity.incorrect.sideeffectsonly)
          n++;
        }

        // The receiver of an unqualified call to a method that an enclosing class inherits is
        // that class's instance.
        @SideEffectsOnly("CountingOuter.this")
        void callInherited() {
          bump();
        }

        @SideEffectsOnly("CountingOuter.this.other")
        void callInheritedNotPermitted() {
          // :: error: (purity.incorrect.sideeffectsonly)
          bump();
        }
      }
    }
  }
}
