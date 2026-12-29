// An object of a local or anonymous class retains the variables and the enclosing instance that the
// class captures.  The analysis does not determine what the class captures, so it treats a new
// object
// of such a class as holding an object whose modification is not permitted.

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

  // An object of a member class of a local class captures what the local class captures.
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
}
