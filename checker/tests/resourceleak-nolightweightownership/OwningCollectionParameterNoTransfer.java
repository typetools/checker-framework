// With -AnoLightweightOwnership, an @OwningCollection parameter does not take ownership of its
// argument, so the caller still owns the collection after the call.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class OwningCollectionParameterNoTransfer {

  @InheritableMustCall("close")
  static class Res implements AutoCloseable {
    @Override
    public void close() {}
  }

  static void take(@OwningCollection List<Res> list) {
    for (Res r : list) {
      r.close();
    }
  }

  void callerDisposes() {
    List<Res> list = new ArrayList<>();
    list.add(new Res());
    take(list);
    for (Res r : list) {
      r.close();
    }
    list.clear();
  }

  void callerAddsAfterCall() {
    List<Res> list = new ArrayList<>();
    take(list);
    list.add(new Res());
    for (Res r : list) {
      r.close();
    }
  }
}
