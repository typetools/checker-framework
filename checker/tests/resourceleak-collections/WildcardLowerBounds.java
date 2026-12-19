// Test for List<? super T> and List<? super Resource> parameters.

import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.MustCallUnknown;

class WildcardLowerBounds {

  // this method do not accept resource collections
  static <T> void clearLowerBounded(List<? super T> l) {
    l.clear();
  }

  // can pass resource collections to this method
  static <T extends @MustCallUnknown Object> void clearAnyLowerBounded(List<? super T> l) {
    // :: error: method.invocation
    l.clear();
  }

  // It may be a List<Resource>.
  static int countResourceLowerBounded(List<? super Resource> l) {
    return l.size();
  }

  static void clearResourceLowerBounded(List<? super Resource> l) {
    // :: error: method.invocation
    l.clear();
  }

  void strings(List<String> strings) {
    clearLowerBounded(strings);
  }

  void resources(@OwningCollection List<Resource> resources) {
    // :: error: argument
    clearLowerBounded(resources);
    countResourceLowerBounded(resources);
    for (Resource r : resources) {
      r.close();
      r.flush();
    }
  }
}
