// The body of a method of an anonymous or local class can run after the enclosing method changes a
// collection that is non-empty where the class is declared.

import java.util.List;

class NestedClassCapturedCollection {

  void anonymousClass(List<String> list) {
    if (!list.isEmpty()) {
      Runnable r =
          new Runnable() {
            @Override
            public void run() {
              // :: error: [method.invocation]
              list.iterator().next();
            }
          };
      list.clear();
      r.run();
    }
  }

  void localClass(List<String> list) {
    if (!list.isEmpty()) {
      class Local {
        void m() {
          // :: error: [method.invocation]
          list.iterator().next();
        }
      }
      list.clear();
      new Local().m();
    }
  }

  // An effectively final local variable whose initializer is non-empty.

  void localVariableAnonymousClass(List<String> list) {
    if (!list.isEmpty()) {
      List<String> l = list;
      l.iterator().next();
      Runnable r =
          new Runnable() {
            @Override
            public void run() {
              // :: error: [method.invocation]
              l.iterator().next();
            }
          };
      list.clear();
      r.run();
    }
  }

  void localVariableLocalClass(List<String> list) {
    if (!list.isEmpty()) {
      List<String> l = list;
      class Local {
        void m() {
          // :: error: [method.invocation]
          l.iterator().next();
        }
      }
      list.clear();
      new Local().m();
    }
  }

  // A final field always refers to the same collection, but the collection can change.
  final List<String> finalField;

  NestedClassCapturedCollection(List<String> list) {
    this.finalField = list;
  }

  void finalFieldAnonymousClass() {
    if (!finalField.isEmpty()) {
      finalField.iterator().next();
      Runnable r =
          new Runnable() {
            @Override
            public void run() {
              // :: error: [method.invocation]
              finalField.iterator().next();
            }
          };
      finalField.clear();
      r.run();
    }
  }

  void finalFieldLocalClass() {
    if (!finalField.isEmpty()) {
      class Local {
        void m() {
          // :: error: [method.invocation]
          finalField.iterator().next();
        }
      }
      finalField.clear();
      new Local().m();
    }
  }
}
