// An indexed loop is not a disposal loop if its body might modify the collection through another
// reference to it, such as a parameter that might alias it.

import java.util.Collections;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class IndexedLoopAliasMutated {

  static void swapFirstTwo(List<Resource> list) {
    Collections.swap(list, 0, 1);
  }

  // :: error: unfulfilled.collection.obligations
  void aliasMutated(@OwningCollection List<Resource> list, List<Resource> alias) {
    for (int i = 0; i < list.size(); i++) {
      if (i == 0) {
        swapFirstTwo(alias);
      }
      list.get(i).close();
      list.get(i).flush();
    }
  }

  @SuppressWarnings("unchecked")
  static void swapFirstTwoObject(Object list) {
    Collections.swap((List<Resource>) list, 0, 1);
  }

  // An Object might be the collection.
  // :: error: unfulfilled.collection.obligations
  void objectAliasMutated(@OwningCollection List<Resource> list, Object alias) {
    for (int i = 0; i < list.size(); i++) {
      if (i == 0) {
        swapFirstTwoObject(alias);
      }
      list.get(i).close();
      list.get(i).flush();
    }
  }

  // A Resource cannot be the collection.
  void resourcePassed(@OwningCollection List<Resource> list, Resource other) {
    for (int i = 0; i < list.size(); i++) {
      swapResource(other);
      list.get(i).close();
      list.get(i).flush();
    }
  }

  static void swapResource(Resource r) {}

  // A List<String> cannot be the List<Resource> that the loop iterates over.
  void otherCollectionMutated(@OwningCollection List<Resource> list, List<String> names) {
    for (int i = 0; i < list.size(); i++) {
      names.add("element");
      list.get(i).close();
      list.get(i).flush();
    }
  }
}
