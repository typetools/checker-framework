// Generic collections need explicit @MustCallUnknown upper-bound to accept resource collections.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.MustCallUnknown;

class ResourceCollectionHelpers {

  static void clearWildcard(List<?> l) {
    l.clear();
  }

  static <T> void clearTypeVariable(List<T> l) {
    l.clear();
  }

  static void clearAny(List<? extends @MustCallUnknown Object> l) {
    // :: error: method.invocation
    l.clear();
  }

  static void clearEmpty(
      @OwningCollectionWithoutObligation List<? extends @MustCallUnknown Object> l) {
    l.clear();
  }

  void strings(List<String> strings) {
    clearWildcard(strings);
    clearTypeVariable(strings);
    clearAny(strings);
    clearEmpty(strings);
  }

  void resources(@OwningCollection List<Resource> resources) {
    // :: error: argument
    clearWildcard(resources);
    // :: error: type.arguments.not.inferred
    clearTypeVariable(resources);
    clearAny(resources);
    // :: error: argument
    clearEmpty(resources);
    for (Resource r : resources) {
      r.close();
      r.flush();
    }
    clearEmpty(resources);
  }

  void nestedWildcard(List<String> strings, List<Resource> resources) {
    List<List<?>> lists = new ArrayList<>();
    lists.add(strings);
    // :: error: argument
    lists.add(resources);
  }
}
