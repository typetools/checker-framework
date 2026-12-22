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
}
