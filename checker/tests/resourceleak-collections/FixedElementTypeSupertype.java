// A collection class whose supertype fixes its element type, such as `TokenList` below, has the
// element type of that supertype, including the annotations on the supertype's type argument.

import java.util.ArrayList;
import org.checkerframework.checker.mustcall.qual.*;

class FixedElementTypeSupertype {

  static class Token {}

  static class TokenList extends ArrayList<@MustCall("close") Token> {}

  void addNotDisposed(@Owning @MustCall("close") Token t) {
    TokenList list = new TokenList();
    // :: error: unfulfilled.collection.obligations
    list.add(t);
  }
}
