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
}
