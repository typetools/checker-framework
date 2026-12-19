// An enhanced `for` loop is not a disposal loop if its body passes the loop's collection to a
// constructor that is not side-effect-free, because the constructor might mutate the collection.

import java.util.Collections;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;
import org.checkerframework.dataflow.qual.SideEffectFree;

class DisposalLoopConstructorMutation {

  static class Reverser {
    Reverser(List<Resource> list) {
      Collections.reverse(list);
    }
  }

  static class Reader {
    @SideEffectFree
    Reader(List<Resource> list) {}
  }

  // :: error: unfulfilled.collection.obligations
  void reverseInLoop(@OwningCollection List<Resource> resources) {
    for (Resource r : resources) {
      r.close();
      r.flush();
      new Reverser(resources);
    }
  }

  void readInLoop(@OwningCollection List<Resource> resources) {
    for (Resource r : resources) {
      r.close();
      r.flush();
      new Reader(resources);
    }
  }
}
