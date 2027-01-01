// An object of a local or anonymous class retains the variables and the enclosing instance that the
// class captures.  It is permitted to modify a new object of such a class unless the class captures
// something whose modification is not permitted.

import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// The constructor of an anonymous class has no side-effect annotation, so each use of one yields a
// `purity.unknown.sideeffectsonly` error.

public class LocalClassSeonly {

  static class Cell {
    int val;

    @SideEffectFree
    Cell() {}
  }

  static class Counter {
    int count;

    @SideEffectFree
    Counter() {}

    @SideEffectsOnly("this")
    void increment() {
      count++;
    }
  }

  int total;

  class Inner {
    @SideEffectFree
    Inner() {}

    @SideEffectsOnly("this")
    void increment() {
      total++;
    }
  }

  @SideEffectsOnly("#1")
  static void modify(Object o) {}

  // The class captures nothing.
  @SideEffectsOnly("#1")
  void capturesNothing(Cell permitted, Cell other) {
    class Local {
      int count;

      @SideEffectFree
      Local() {}

      @SideEffectsOnly("this")
      void increment() {
        count++;
        this.count++;
        helper();
      }

      @SideEffectsOnly("this")
      void helper() {
        Local self = this;
        self.count++;
      }
    }
    Local l = new Local();
    l.increment();
    modify(l);
    l.count++;
    modify(new Local[] {new Local()});
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(other);
  }

  @SideEffectsOnly("#1")
  void localRecord(Cell permitted, Cell other) {
    record Pair(Cell first, int second) {
      // javac inserts a call to the constructor of `java.lang.Record`, which has no side-effect
      // annotation.
      @SideEffectsOnly("this")
      // :: error: (purity.unknown.sideeffectsonly)
      Pair {}
    }
    Pair p1 = new Pair(new Cell(), 1);
    modify(p1);
    Pair p2 = new Pair(permitted, 1);
    modify(p2);
    Pair p3 = new Pair(other, 1);
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(p3);
  }

  @SideEffectsOnly("#1")
  void anonymousCapturesNothing(Cell permitted) {
    Counter c =
        // :: error: (purity.unknown.sideeffectsonly)
        new Counter() {
          int decrements;

          @Override
          @SideEffectsOnly("this")
          void increment() {
            count++;
            decrements--;
          }
        };
    c.increment();
    modify(c);
  }

  // The class captures only variables whose values are fresh, permitted, or immutable.
  @SideEffectsOnly("#1")
  void capturesPermittedVariables(Cell permitted, String s, int i) {
    Cell fresh = new Cell();
    Cell alias = permitted;
    class Local {
      @SideEffectFree
      Local() {}

      @SideEffectsOnly("this")
      void use() {
        Object o1 = fresh;
        Object o2 = permitted;
        Object o3 = alias;
        Object o4 = s + i;
      }
    }
    Local l = new Local();
    modify(l);
    modify(new Local[] {new Local()});
  }

  @SideEffectsOnly("#1")
  static void clearFirst(Cell[] cells) {
    cells[0] = null;
  }

  // A store into a field of an object of the local class changes only that object, so it neither
  // modifies nor publishes the array that the class captures.
  @SideEffectsOnly("this")
  void ownFieldStoreInLocalClass() {
    Cell[] a = new Cell[1];
    class Local {
      Cell own;

      @SideEffectFree
      Local() {}

      @SideEffectFree
      int len() {
        return a.length;
      }

      @SideEffectsOnly("this")
      void set(Cell b) {
        this.own = b;
      }
    }
    clearFirst(a);
  }

  Cell[] savedCells;

  // A store into a field of an object of the local class does not change a published array, which
  // is not an object of that class.
  @SideEffectsOnly("this.savedCells")
  void ownFieldStoreInLocalClassWithPublishedArray() {
    Cell[] a = new Cell[1];
    this.savedCells = a;
    class Local {
      Cell own;

      @SideEffectFree
      Local() {}

      @SideEffectsOnly("this")
      void set(Cell b) {
        this.own = b;
      }
    }
    clearFirst(a);
  }

  static class Wrapper {
    Object held;

    @SideEffectsOnly("this")
    Wrapper(Object held) {
      this.held = held;
    }
  }

  Wrapper[] savedWrappers;

  // A published array might reach an object of the local class through a `Wrapper`, and other code
  // might then store any object into that object.
  @SideEffectsOnly("this.savedWrappers")
  void ownFieldStoreInLocalClassWithPublishedWrapper() {
    class Local {
      Cell own;

      @SideEffectFree
      Local() {}

      @SideEffectsOnly("this")
      void set(Cell b) {
        this.own = b;
      }
    }
    Local l = new Local();
    Wrapper[] a = {new Wrapper(l)};
    this.savedWrappers = a;
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(a);
  }

  @SideEffectsOnly("#1")
  void capturesUnpermittedParameter(Cell permitted, Cell other) {
    class Local {
      Cell c = other;

      @SideEffectFree
      Local() {}
    }
    Local l = new Local();
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(l);
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(new Local[] {new Local()});
  }

  // A new object that is not held by a local variable retains the captured variable too.
  @SideEffectsOnly("#1")
  void inlineObjectCapturesUnpermittedParameter(Cell permitted, Cell other) {
    class Local {
      Cell c = other;

      @SideEffectFree
      Local() {}

      @SideEffectsOnly("this")
      void edit() {
        c.val++;
      }
    }
    // :: error: (purity.incorrect.sideeffectsonly)
    new Local().edit();
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(new Local());
  }

  @SideEffectsOnly("#1")
  void inlineObjectCapturesPermittedVariables(Cell permitted, String s) {
    Cell fresh = new Cell();
    class Local {
      Cell c = permitted;

      @SideEffectFree
      Local() {}

      @SideEffectsOnly("this")
      void edit() {
        c.val++;
        Object o1 = fresh;
        Object o2 = s;
      }
    }
    new Local().edit();
    modify(new Local());
  }

  @SideEffectsOnly("#1")
  void capturesUnpermittedContents(Cell permitted, Cell other) {
    Cell[] array = {other};
    class Local {
      Cell[] a = array;

      @SideEffectFree
      Local() {}
    }
    Local l = new Local();
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(l);
  }

  // The new object holds the array that `array` holds, so the store changes that array.
  @SideEffectsOnly("#1")
  void storeThroughCapturingObject(Cell permitted, Cell other) {
    Cell[] array = {new Cell()};
    class Local {
      Cell[] a = array;

      @SideEffectFree
      Local() {}
    }
    Local l = new Local();
    // :: error: (purity.incorrect.sideeffectsonly)
    l.a[0] = other;
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(array);
  }

  @SideEffectsOnly("#1")
  void superclassCapturesUnpermittedParameter(Cell permitted, Cell other) {
    class Base {
      Cell c = other;

      @SideEffectFree
      Base() {}
    }
    class Derived extends Base {
      @SideEffectFree
      Derived() {}
    }
    Derived d = new Derived();
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(d);
  }

  @SideEffectsOnly("#1")
  void anonymousCapturesUnpermittedParameter(Cell permitted, Cell other) {
    Counter c =
        // :: error: (purity.unknown.sideeffectsonly)
        new Counter() {
          Cell saved = other;
        };
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(c);
  }

  // The class uses the enclosing instance, which is reached through the new object.
  @SideEffectsOnly("#1")
  void usesUnpermittedEnclosingField(Cell permitted) {
    class Local {
      @SideEffectFree
      Local() {}

      @SideEffectsOnly("this")
      void increment() {
        total++;
      }
    }
    Local l = new Local();
    // :: error: (purity.incorrect.sideeffectsonly)
    l.increment();
  }

  @SideEffectsOnly("#1")
  void usesUnpermittedEnclosingThis(Cell permitted) {
    class Local {
      LocalClassSeonly outer = LocalClassSeonly.this;

      @SideEffectFree
      Local() {}
    }
    Local l = new Local();
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(l);
  }

  @SideEffectsOnly("#1")
  void usesUnpermittedEnclosingMethod(Cell permitted) {
    Counter c =
        // :: error: (purity.unknown.sideeffectsonly)
        new Counter() {
          @Override
          @SideEffectsOnly("this")
          void increment() {
            addToTotal();
          }
        };
    // :: error: (purity.incorrect.sideeffectsonly)
    c.increment();
  }

  @SideEffectsOnly("this")
  void addToTotal() {
    total++;
  }

  // The superclass is an inner class, so the new object has an enclosing instance.
  @SideEffectsOnly("#1")
  void superclassHasUnpermittedEnclosingInstance(Cell permitted) {
    class Local extends Inner {
      @SideEffectFree
      Local() {}
    }
    Local l = new Local();
    // :: error: (purity.incorrect.sideeffectsonly)
    l.increment();
    // :: error: (purity.unknown.sideeffectsonly)
    Inner i = new Inner() {};
    // :: error: (purity.incorrect.sideeffectsonly)
    i.increment();
  }

  static LocalClassSeonly foreign = new LocalClassSeonly();

  // The constructor chooses the enclosing instance of the `Inner` part.
  static class InnerOfForeign extends Inner {
    @SideEffectFree
    InnerOfForeign() {
      foreign.super();
    }
  }

  // The enclosing instance of the `Inner` part is that of the object itself.
  class InnerOfSame extends Inner {
    @SideEffectFree
    InnerOfSame() {}
  }

  // `increment` modifies `foreign`, not `this`.
  @SideEffectsOnly("this")
  void superclassHasForeignEnclosingInstance() {
    class Local extends InnerOfForeign {
      @SideEffectFree
      Local() {}
    }
    Local original = new Local();
    Local copy = original;
    // :: error: (purity.unknown.sideeffectsonly)
    copy.increment();
  }

  @SideEffectsOnly("this")
  void superclassHasSameEnclosingInstance() {
    class Local extends InnerOfSame {
      @SideEffectFree
      Local() {}
    }
    Local original = new Local();
    Local copy = original;
    copy.increment();
  }

  @SideEffectsOnly("#1")
  void createsInnerObject(Cell permitted) {
    class Local {
      Inner i = new Inner();

      @SideEffectFree
      Local() {}
    }
    Local l = new Local();
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(l);
  }

  @SideEffectsOnly("#1")
  void createsObjectOfCapturingLocalClass(Cell permitted) {
    class Capturing {
      LocalClassSeonly outer = LocalClassSeonly.this;

      @SideEffectFree
      Capturing() {}
    }
    class Local {
      Capturing c = new Capturing();

      @SideEffectFree
      Local() {}
    }
    Local l = new Local();
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(l);
  }

  // The nested class `Sub` inherits `total`, but the use in `Local` is not within `Sub`.
  @SideEffectsOnly("#1")
  void nestedClassInheritsEnclosingField(Cell permitted) {
    class Local {
      @SideEffectFree
      Local() {}

      static class Sub extends LocalClassSeonly {
        @SideEffectsOnly("this")
        void incrementOwn() {
          total++;
        }
      }

      @SideEffectsOnly("this")
      void increment() {
        total++;
      }
    }
    Local l = new Local();
    // :: error: (purity.incorrect.sideeffectsonly)
    l.increment();
  }

  @SideEffectsOnly("this")
  void usesPermittedEnclosingInstance() {
    class Local {
      @SideEffectFree
      Local() {}

      @SideEffectsOnly("this")
      void increment() {
        total++;
      }
    }
    Local l = new Local();
    l.increment();
    // :: error: (purity.unknown.sideeffectsonly)
    Inner i = new Inner() {};
    i.increment();
  }

  // An object of a member class of a local class captures what the local class captures.
  @SideEffectsOnly("#1")
  void memberOfCaptureFreeLocalClass(Cell permitted) {
    class Wrapper {
      @SideEffectFree
      Wrapper() {}

      class Child {
        int count;

        @SideEffectFree
        Child() {}

        @SideEffectsOnly("this")
        void increment() {
          count++;
        }
      }
    }
    Wrapper w = new Wrapper();
    Wrapper.Child c = w.new Child();
    c.increment();
  }

  @SideEffectsOnly("#1")
  void memberOfLocalClassUsesUnpermittedEnclosingField(Cell permitted) {
    class Wrapper {
      @SideEffectFree
      Wrapper() {}

      class Child {
        @SideEffectFree
        Child() {}

        @SideEffectsOnly("this")
        void increment() {
          total++;
        }
      }
    }
    Wrapper w = new Wrapper();
    Wrapper.Child c = w.new Child();
    // :: error: (purity.incorrect.sideeffectsonly)
    c.increment();
  }

  // An object of a static member class of a local class retains nothing that the local class
  // captures, because it has no enclosing instance.
  @SideEffectsOnly("#1")
  void staticMemberOfCapturingLocalClass(Cell permitted, Cell other) {
    class Wrapper {
      Cell c = other;

      @SideEffectFree
      Wrapper() {}

      static class Nested {
        int count;

        @SideEffectFree
        Nested() {}

        @SideEffectsOnly("this")
        void increment() {
          count++;
        }
      }

      class Child {
        int count;

        @SideEffectFree
        Child() {}

        @SideEffectsOnly("this")
        void increment() {
          count++;
        }
      }
    }
    Wrapper.Nested n = new Wrapper.Nested();
    n.increment();
    Wrapper w = new Wrapper();
    Wrapper.Child c = w.new Child();
    // :: error: (purity.incorrect.sideeffectsonly)
    c.increment();
  }

  interface Identified {
    @Pure
    default int id() {
      return 0;
    }
  }

  // `Identified.super` is the new object, not the enclosing instance.
  @SideEffectsOnly("#1")
  void interfaceSuperCall(Cell permitted) {
    class Local implements Identified {
      int count;

      @SideEffectFree
      Local() {}

      @SideEffectsOnly("this")
      void increment() {
        count += Identified.super.id();
      }
    }
    Local l = new Local();
    l.increment();
  }

  // The declared type of a captured variable is mutable, but its value is immutable.
  @SideEffectsOnly("#1")
  void capturesImmutableValue(Cell permitted, int i) {
    Object boxed = i;
    class Local {
      Object value = boxed;

      @SideEffectFree
      Local() {}
    }
    modify(new Local());
    Local l = new Local();
    modify(l);
  }

  @SideEffectsOnly("#1")
  void capturesPossiblyMutableValue(Cell permitted, Cell other, int i, boolean flag) {
    Object value = flag ? i : other;
    class Local {
      Object saved = value;

      @SideEffectFree
      Local() {}
    }
    // :: error: (purity.incorrect.sideeffectsonly)
    modify(new Local());
  }

  // The object under construction has no enclosing instance.
  static class CapturedByConstructor {
    int count;

    @SideEffectsOnly("this")
    CapturedByConstructor() {
      class Local {
        @SideEffectFree
        Local() {}

        @SideEffectsOnly("this")
        void bump() {
          CapturedByConstructor.this.count++;
        }
      }
      Local l = new Local();
      l.bump();
    }
  }

  // The enclosing instance of the object under construction existed before the call.
  class InnerCapturedByConstructor {
    int count;

    @SideEffectsOnly("this")
    InnerCapturedByConstructor() {
      class Local {
        @SideEffectFree
        Local() {}

        @SideEffectsOnly("this")
        void bump() {
          InnerCapturedByConstructor.this.count++;
          total++;
        }
      }
      Local l = new Local();
      // :: error: (purity.incorrect.sideeffectsonly)
      l.bump();
    }
  }

  // A captured local variable might hold the object under construction, whose enclosing instance
  // existed before the call.
  class AliasCapturedByConstructor {
    @SideEffectsOnly("this")
    void bumpTotal() {
      total++;
    }

    @SideEffectsOnly("this")
    AliasCapturedByConstructor() {
      AliasCapturedByConstructor captured = this;
      class Local {
        AliasCapturedByConstructor c = captured;

        @SideEffectFree
        Local() {}

        @SideEffectsOnly("this")
        void edit() {
          c.bumpTotal();
        }
      }
      // :: error: (purity.incorrect.sideeffectsonly)
      ((Local) new Local()).edit();
    }

    @SideEffectsOnly("LocalClassSeonly.this")
    AliasCapturedByConstructor(int unused) {
      AliasCapturedByConstructor captured = this;
      class Local {
        AliasCapturedByConstructor c = captured;

        @SideEffectFree
        Local() {}

        @SideEffectsOnly("this")
        void edit() {
          c.bumpTotal();
        }
      }
      ((Local) new Local()).edit();
    }
  }
}
