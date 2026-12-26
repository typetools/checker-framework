// The body of a method of an anonymous or local class can run after the enclosing method releases a
// lock that it holds where the class is declared.

import org.checkerframework.checker.lock.qual.GuardedBy;

class NestedClassLockHeld {

  final Object lock = new Object();

  @GuardedBy("lock") MyClass guarded = new MyClass();

  static class MyClass {
    int x;
  }

  void anonymousClass() {
    synchronized (lock) {
      guarded.x = 0;
      new Runnable() {
        @Override
        public void run() {
          // :: error: [lock.not.held]
          guarded.x = 1;
        }

        void acquiresLock() {
          synchronized (lock) {
            guarded.x = 2;
          }
        }
      };
    }
  }

  void localClass() {
    synchronized (lock) {
      class Local {
        void m() {
          // :: error: [lock.not.held]
          guarded.x = 3;
        }
      }
    }
  }

  static @GuardedBy("NestedClassLockHeld.class") MyClass guardedByClass = new MyClass();

  void classLiteralLock() {
    synchronized (NestedClassLockHeld.class) {
      guardedByClass.x = 0;
      new Runnable() {
        @Override
        public void run() {
          // :: error: [lock.not.held]
          guardedByClass.x = 1;
        }
      };
      class Local {
        void m() {
          // :: error: [lock.not.held]
          guardedByClass.x = 2;
        }
      }
    }
  }

  // The lock `this` is considered held in a constructor or initializer, but not in a method of a
  // class that is declared there.

  NestedClassLockHeld() {
    new Object() {
      @GuardedBy("this") MyClass guardedByThis = new MyClass();

      void m() {
        // :: error: [lock.not.held]
        guardedByThis.x = 1;
      }

      synchronized void synchronizedMethod() {
        guardedByThis.x = 2;
      }
    };
  }

  {
    class Local {
      @GuardedBy("this") MyClass guardedByThis = new MyClass();

      void m() {
        // :: error: [lock.not.held]
        guardedByThis.x = 1;
      }
    }
  }

  // The lock `this` is considered held in the initializers and constructor of a local class, but
  // not in its methods.

  void localClassWithFieldInitializer() {
    class Local {
      int y = 0;

      @GuardedBy("this") MyClass guardedByThis = new MyClass();

      Local() {
        guardedByThis.x = 1;
      }

      void m() {
        // :: error: [lock.not.held]
        guardedByThis.x = 2;
      }
    }
  }

  void localClassWithInitializerBlock() {
    class Local {
      @GuardedBy("this") MyClass guardedByThis;

      {
        guardedByThis = new MyClass();
        guardedByThis.x = 1;
      }

      void m() {
        // :: error: [lock.not.held]
        guardedByThis.x = 2;
      }
    }
  }
}
