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

  // A List<String> cannot be the List<Resource> that the loop iterates over.
  void otherCollectionMutated(@OwningCollection List<Resource> list, List<String> names) {
    for (int i = 0; i < list.size(); i++) {
      names.add("element");
      list.get(i).close();
      list.get(i).flush();
    }
  }
}
