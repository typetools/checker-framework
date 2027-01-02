// The body of a method of an anonymous or local class can run long after the class declaration, so
// it must not use the enclosing method's refinements of expressions that other code can change.

import org.checkerframework.checker.initialization.qual.UnknownInitialization;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;

class NestedClassCapturedRefinement {

  @Nullable Object f = "a";
  final @Nullable Object finalField;
  @MonotonicNonNull Object monotonicField;
  static @Nullable Object staticField = "a";
  @Nullable Object[] array = new @Nullable Object[] {"a"};

  NestedClassCapturedRefinement(@Nullable Object arg) {
    this.finalField = arg;
  }

  @Pure
  @Nullable Object getF() {
    return f;
  }

  void anonymousClass() {
    if (f != null) {
      Runnable r =
          new Runnable() {
            @Override
            public void run() {
              // :: error: [dereference.of.nullable]
              f.toString();
            }
          };
      f = null;
      r.run();
    }
  }

  void anonymousClassQualifiedThis() {
    if (this.f != null) {
      new Runnable() {
        @Override
        public void run() {
          // :: error: [dereference.of.nullable]
          NestedClassCapturedRefinement.this.f.toString();
        }
      };
    }
  }

  void staticFieldRefinement() {
    if (staticField != null) {
      new Runnable() {
        @Override
        public void run() {
          // :: error: [dereference.of.nullable]
          staticField.toString();
        }
      };
    }
  }

  void arrayElement(@Nullable Object[] a) {
    if (a.length > 0 && a[0] != null) {
      new Runnable() {
        @Override
        public void run() {
          // :: error: [dereference.of.nullable]
          a[0].toString();
        }
      };
    }
  }

  void methodCall() {
    if (getF() != null) {
      new Runnable() {
        @Override
        public void run() {
          // :: error: [dereference.of.nullable]
          getF().toString();
        }
      };
    }
  }

  @Pure
  static @Nullable Object getStaticField() {
    return staticField;
  }

  // No other code can modify the receiver or arguments of the call, but other code can change the
  // state that the method reads.
  void staticMethodCall() {
    if (getStaticField() != null) {
      getStaticField().toString();
      class Local {
        void m() {
          // :: error: [dereference.of.nullable]
          getStaticField().toString();
        }
      }
      Runnable r =
          new Runnable() {
            @Override
            public void run() {
              // :: error: [dereference.of.nullable]
              getStaticField().toString();
            }
          };
      staticField = null;
      r.run();
    }
  }

  static NestedClassCapturedRefinement instance = new NestedClassCapturedRefinement("a");

  @Pure
  static NestedClassCapturedRefinement getInstance() {
    return instance;
  }

  // The field is final, but the method call in its receiver can return a different object.
  void finalFieldOfStaticMethodCall() {
    if (getInstance().finalField != null) {
      getInstance().finalField.toString();
      new Runnable() {
        @Override
        public void run() {
          // :: error: [dereference.of.nullable]
          getInstance().finalField.toString();
        }
      };
    }
  }

  void fieldOfLocal(NestedClassCapturedRefinement other) {
    if (other.f != null) {
      new Runnable() {
        @Override
        public void run() {
          // :: error: [dereference.of.nullable]
          other.f.toString();
        }
      };
    }
  }

  // The initializers of an anonymous class run when the class is instantiated, which is where the
  // class is declared.
  void anonymousClassInitializer() {
    if (f != null) {
      new Object() {
        String s = f.toString();

        {
          f.toString();
        }

        void m() {
          // :: error: [dereference.of.nullable]
          f.toString();
        }

        class Member {
          // :: error: [dereference.of.nullable]
          String s2 = f.toString();
        }
      };
    }
  }

  // A local class can be instantiated long after its declaration.  Each kind of code is in its own
  // class because dereferencing `f` in one initializer refines `f` in the code that runs after it.
  void localClass() {
    if (f != null) {
      class FieldInitializer {
        // :: error: [dereference.of.nullable]
        String s = f.toString();
      }
      class InitializerBlock {
        {
          // :: error: [dereference.of.nullable]
          f.toString();
        }
      }
      class Constructor {
        Constructor() {
          // :: error: [dereference.of.nullable]
          f.toString();
        }
      }
      class Method {
        void m() {
          // :: error: [dereference.of.nullable]
          f.toString();
        }
      }
      f = null;
      new FieldInitializer();
      new InitializerBlock();
      new Constructor();
      new Method().m();
    }
  }

  // No code can invalidate these refinements.
  void unchangeable(@Nullable Object param) {
    if (finalField != null && monotonicField != null && param != null) {
      Object local = param;
      new Runnable() {
        @Override
        public void run() {
          finalField.toString();
          monotonicField.toString();
          param.toString();
          local.toString();
        }
      };
      class Local {
        String s = finalField.toString() + monotonicField + param.toString() + local.toString();

        void m() {
          finalField.toString();
          monotonicField.toString();
          param.toString();
          local.toString();
        }
      }
    }
  }

  // A method can use a refinement that it establishes itself.
  void refinedInMethod() {
    new Runnable() {
      @Override
      public void run() {
        if (f != null) {
          f.toString();
        }
      }
    };
  }

  static class Generic<T> {
    T value;

    Generic(T value) {
      this.value = value;
    }
  }

  void genericField(Generic<@Nullable String> g) {
    if (g.value != null) {
      new Runnable() {
        @Override
        public void run() {
          // :: error: [dereference.of.nullable]
          g.value.toString();
        }
      };
    }
  }

  // Once a field is initialized, it remains initialized, so a nested class retains that fact.
  static class Initialization {
    Object g;

    Initialization() {
      g = new Object();
      Runnable r =
          new Runnable() {
            @Override
            public void run() {
              g.toString();
            }
          };
    }

    static void unknownInitialization(@UnknownInitialization Initialization p) {
      if (p.g != null) {
        new Runnable() {
          @Override
          public void run() {
            p.g.toString();
          }
        };
      }
    }
  }
}
