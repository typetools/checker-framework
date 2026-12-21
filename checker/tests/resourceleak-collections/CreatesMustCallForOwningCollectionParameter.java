// A method whose @OwningCollection parameter is also a @CreatesMustCallFor target takes ownership
// of the argument when it returns normally, so the caller has no obligation for the elements that
// the method inserts.  If the method throws an exception, the caller keeps ownership, and with it
// the obligations of any elements that the method inserted.

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class CreatesMustCallForOwningCollectionParameter {

  @CreatesMustCallFor("#1")
  static void fillAndDispose(@OwningCollection List<Resource> list) {
    list.add(new Resource());
    for (Resource r : list) {
      r.close();
      r.flush();
    }
  }

  @CreatesMustCallFor("#1")
  static void fillAndDisposeOrThrow(@OwningCollection List<Resource> list) throws IOException {
    list.add(new Resource());
    for (Resource r : list) {
      r.close();
      r.flush();
    }
  }

  void transferEmpty() {
    List<Resource> list = new ArrayList<>();
    fillAndDispose(list);
  }

  void transferNonEmpty() {
    List<Resource> list = new ArrayList<>();
    list.add(new Resource());
    fillAndDispose(list);
  }

  void exceptionalExitKeepsObligations() throws IOException {
    List<Resource> list = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    fillAndDisposeOrThrow(list);
  }

  void exceptionalExitDisposes() throws IOException {
    List<Resource> list = new ArrayList<>();
    try {
      fillAndDisposeOrThrow(list);
    } catch (IOException e) {
      for (Resource r : list) {
        r.close();
        r.flush();
      }
      throw e;
    }
  }
}
