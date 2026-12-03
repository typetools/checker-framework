// An enhanced `for` loop over a cast of a collection disposes of the collection's elements.

import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class EnhancedForLoopOverCast {

  void loopOverCast(@OwningCollection List<Resource> list) {
    for (Resource r : (List<Resource>) list) {
      r.close();
      r.flush();
    }
  }
}
