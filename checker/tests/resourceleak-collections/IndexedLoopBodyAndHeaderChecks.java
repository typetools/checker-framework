// Tests of the header and body rules for an indexed `for` disposal loop.

import java.util.Collections;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class IndexedLoopBodyAndHeaderChecks {

  int i;

  static class Holder {
    @NotOwningCollection List<Resource> list;
  }

  static void swapFirstTwo(List<Resource> list) {}

  // A `byte` index variable overflows to -128 after 127, so the loop does not reach the end of a
  // collection that has more than 128 elements.
  // :: error: unfulfilled.collection.obligations
  void byteIndex(@OwningCollection List<Resource> list) {
    for (byte i = 0; i < list.size(); i++) {
      list.get(i).close();
      list.get(i).flush();
    }
  }

  void varIndex(@OwningCollection List<Resource> list) {
    for (var i = 0; i < list.size(); i++) {
      list.get(i).close();
      list.get(i).flush();
    }
  }

  // Incrementing the field `this.i` does not change the index variable `i`.
  void incrementFieldWithIndexName(@OwningCollection List<Resource> list) {
    for (int i = 0; i < list.size(); i++) {
      list.get(i).close();
      list.get(i).flush();
      this.i++;
      this.i += 1;
      this.i = 0;
    }
  }

  // `swapFirstTwo` might reorder the elements, so the loop might skip an element.
  // :: error: unfulfilled.collection.obligations
  void conditionalArgument(@OwningCollection List<Resource> list, List<Resource> l2, boolean b) {
    for (int i = 0; i < list.size(); i++) {
      list.get(i).close();
      list.get(i).flush();
      swapFirstTwo(b ? list : l2);
    }
  }

  // Creating the anonymous object runs its initializer, which reorders the elements.
  // :: error: unfulfilled.collection.obligations
  void anonymousClassInitializer(@OwningCollection List<Resource> list) {
    for (int i = 0; i < list.size(); i++) {
      list.get(i).close();
      list.get(i).flush();
      new Object() {
        {
          Collections.reverse(list);
        }
      };
    }
  }

  // The lambda might run during the loop and reorder the elements.
  // :: error: unfulfilled.collection.obligations
  void lambdaMutatesCollection(@OwningCollection List<Resource> list) {
    for (int i = 0; i < list.size(); i++) {
      list.get(i).close();
      list.get(i).flush();
      Runnable r = () -> Collections.reverse(list);
      r.run();
    }
  }

  // A later access to a field with the same name as the collection does not hide the access to
  // the header collection.
  void accessFieldWithCollectionName(@OwningCollection List<Resource> list, Holder h) {
    for (int i = 0; i < list.size(); i++) {
      list.get(i).close();
      list.get(i).flush();
      h.list.get(i);
    }
  }
}
