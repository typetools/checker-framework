package org.checkerframework.afu.annotator.find;

import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.Multimaps;
import com.google.common.collect.SetMultimap;
import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.WildcardTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Types;
import com.sun.tools.javac.tree.JCTree;
import com.sun.tools.javac.tree.JCTree.JCAnnotatedType;
import com.sun.tools.javac.tree.JCTree.JCAnnotation;
import com.sun.tools.javac.tree.JCTree.JCArrayTypeTree;
import com.sun.tools.javac.tree.JCTree.JCBlock;
import com.sun.tools.javac.tree.JCTree.JCClassDecl;
import com.sun.tools.javac.tree.JCTree.JCCompilationUnit;
import com.sun.tools.javac.tree.JCTree.JCExpression;
import com.sun.tools.javac.tree.JCTree.JCFieldAccess;
import com.sun.tools.javac.tree.JCTree.JCIdent;
import com.sun.tools.javac.tree.JCTree.JCMethodDecl;
import com.sun.tools.javac.tree.JCTree.JCModifiers;
import com.sun.tools.javac.tree.JCTree.JCNewArray;
import com.sun.tools.javac.tree.JCTree.JCNewClass;
import com.sun.tools.javac.tree.JCTree.JCTypeApply;
import com.sun.tools.javac.tree.JCTree.JCTypeParameter;
import com.sun.tools.javac.tree.JCTree.JCVariableDecl;
import com.sun.tools.javac.tree.JCTree.JCWildcard;
import com.sun.tools.javac.tree.TreeInfo;
import com.sun.tools.javac.util.Position;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.Name;
import javax.lang.model.type.NullType;
import org.checkerframework.afu.annotator.Main;
import org.checkerframework.afu.annotator.scanner.TreePathUtil;
import org.checkerframework.afu.annotator.specification.IndexFileSpecification;
import org.checkerframework.afu.scenelib.el.AnnotationDef;
import org.checkerframework.afu.scenelib.el.TypePathEntry;
import org.checkerframework.afu.scenelib.io.ASTIndex;
import org.checkerframework.afu.scenelib.io.ASTPath;
import org.checkerframework.afu.scenelib.io.ASTRecord;
import org.checkerframework.afu.scenelib.io.DebugWriter;
import org.checkerframework.afu.scenelib.type.DeclaredType;
import org.checkerframework.afu.scenelib.type.Type;
import org.checkerframework.checker.modifiability.qual.IteratorPolyMod;
import org.checkerframework.checker.modifiability.qual.Modifiable;
import org.checkerframework.checker.modifiability.qual.Shrinkable;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.regex.qual.Regex;
import org.checkerframework.common.value.qual.StaticallyExecutable;
import org.objectweb.asm.TypePath;

/**
 * A {@link TreeScanner} that is able to locate program elements in an AST based on {@code
 * Criteria}. {@link #getInsertionsByPosition(JCTree.JCCompilationUnit,List)} scans a tree and
 * creates (in field {@code insertions}) a mapping of source positions (as character offsets) to
 * insertion text.
 */
public class TreeFinder extends TreeScanner<Void, @Shrinkable @IteratorPolyMod List<Insertion>> {
  /** Debugging logger. */
  public static final DebugWriter dbug = new DebugWriter(false);

  /** Warning logger. */
  public static final DebugWriter warn = new DebugWriter(false);

  /**
   * String representation of regular expression matching a comment in Java code. The part before
   * {@code |} matches a single-line comment, and the part after matches a multi-line comment, which
   * breaks down as follows (adapted from <a
   * href="https://perldoc.perl.org/perlfaq6.html#How-do-I-use-a-regular-expression-to-strip-C-style-comments-from-a-file%3f">Perl
   * FAQ</a>):
   *
   * <pre>
   *          /\*         ##  Start of comment
   *          [^*]*\*+    ##  Non-* followed by 1-or-more *s
   *          (
   *              [^/*][^*]*\*+
   *          )*          ##  0 or more things which don't start with /
   *                      ##    but do end with '*'
   *          /           ##  End of comment
   * </pre>
   *
   * Note: Care must be taken to avoid false comment matches starting inside a string literal.
   * Ensuring that the code segment being matched starts at an AST node boundary is sufficient to
   * prevent this complication.
   */
  private static final String comment = "//.*$|/\\*[^*]*+\\*++(?:[^*/][^*]*+\\*++)*+/";

  /** Regular expression matching a character or string literal. */
  private static final String literal =
      "'(?:(?:\\\\(?:'|[^']*+))|[^\\\\'])'|\"(?:\\\\.|[^\\\\\"])*\"";

  /**
   * Regular expression matching a non-commented instance of {@code /} that is not part of a
   * comment-starting delimiter.
   */
  private static final String nonDelimSlash = "/(?=[^*/])";

  /**
   * Returns a regular expression matching "anything but" {@code c}: a single comment, character or
   * string literal, or non-{@code c} character.
   *
   * @param c a character not to match
   * @return a regex that matches anything other than the given character
   */
  @StaticallyExecutable
  @SuppressWarnings("regex:return") // the returned string is a valid regex
  private static final @Regex String otherThan(char c) {
    String cEscaped =
        switch (c) {
          case '/', '"', '\'' -> ""; // already present in class defn
          case '\\', '[', ']' -> "\\" + c; // escape!
          default -> String.valueOf(c);
        };

    // escape if necessary for use in character class

    return "[^/'"
        + cEscaped
        + "\"]|"
        + "|"
        + literal
        + "|"
        + comment
        + (c == '/' ? "" : nonDelimSlash);
  }

  /**
   * If this code location is not an array type, returns null. Otherwise, starting at an array type,
   * walks up the AST as long as still an array, and stops at the largest containing array (with
   * nothing but arrays in between).
   *
   * @param p a tree path
   * @return a path to the largest containing array, or null if none
   */
  public static TreePath largestContainingArray(TreePath p) {
    if (!(p.getLeaf() instanceof ArrayTypeTree)) {
      return null;
    }
    while (p.getParentPath().getLeaf() instanceof ArrayTypeTree) {
      p = p.getParentPath();
    }
    assert p.getLeaf() instanceof ArrayTypeTree;
    return p;
  }

  /**
   * Returns the position of the first (non-commented) instance of a character at or after the given
   * position.
   *
   * @param c the character to search for
   * @param start the position at which to start searching. Must not be inside a comment.
   * @return the position of the first instance of {@code c} after position {@code start}
   * @see #getNthInstanceInRange(char, int, int, int)
   */
  private int getFirstInstanceAfter(char c, int start) {
    return getNthInstanceInRange(c, start, Integer.MAX_VALUE, 1);
  }

  /**
   * Returns the position of the {@code n}th (non-commented, non-quoted) instance of a character
   * between the given positions, or the last instance if {@code n==0}. (Assumes position is not
   * inside a comment.)
   *
   * @param c the character being sought
   * @param start position at which the search starts (inclusive)
   * @param end position at which the search ends (exclusive)
   * @param n number of repetitions, or 0 for last occurrence
   * @return position of match in {@code tree}, or -1 if match not found
   */
  private int getNthInstanceInRange(char c, int start, int end, int n) {
    if (end < 0) {
      throw new IllegalArgumentException("negative end position");
    }
    if (n < 0) {
      throw new IllegalArgumentException("negative count");
    }

    try {
      CharSequence s = tree.getSourceFile().getCharContent(true);
      int count = n;
      int pos = Position.NOPOS;
      int stop = Math.min(end, s.length());
      String cQuoted = c == '/' ? nonDelimSlash : Pattern.quote(String.valueOf(c));
      @Regex String regex = "(?:" + otherThan(c) + ")*+" + cQuoted;
      Pattern p = Pattern.compile(regex, Pattern.MULTILINE);
      Matcher m = p.matcher(s).region(start, stop);

      // using n==0 for "last" ensures that {@code (--n == 0)} is always
      // false, (reasonably) assuming no underflow
      while (m.find()) {
        pos = m.end() - 1;
        if (--count == 0) {
          break;
        }
      }
      // positive count means search halted before nth instance was found
      return count > 0 ? Position.NOPOS : pos;
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }

  // Find a node's parent in the current source tree.
  private Tree parent(Tree node) {
    TreePath parentPath = getPath(node).getParentPath();
    return (parentPath == null) ? null : parentPath.getLeaf();
  }

  /** An alternative to TreePath.getPath(CompilationUnitTree,Tree) that caches its results. */
  public TreePath getPath(Tree target) {
    if (treePathCache.containsKey(target)) {
      return treePathCache.get(target);
    }
    TreePath result = TreePath.getPath(tree, target);
    treePathCache.put(target, result);
    return result;
  }

  /** The cache for {@link #getPath}: maps each tree to its path in the compilation unit. */
  @Modifiable Map<Tree, TreePath> treePathCache = new HashMap<>();

  /**
   * Returns the AST record for {@code node}.
   *
   * @param node a tree in the compilation unit
   * @return the AST record for {@code node}
   */
  private ASTRecord astRecord(Tree node) {
    Map<Tree, ASTRecord> index = ASTIndex.indexOf(tree);
    return index.get(node);
  }

  /**
   * An AST record and the source position at which to insert a type annotation.
   *
   * @param astRecord the AST record for the tree
   * @param pos the source position at which to insert a type annotation
   */
  private record ASTRecordAndPosition(ASTRecord astRecord, int pos) {}

  /**
   * Determines the insertion position for type annotations on various elements. For instance, type
   * annotations for a declaration should be placed before the type rather than the variable name.
   */
  private final class TypePositionFinder extends TreeScanner<ASTRecordAndPosition, Insertion> {

    /** Creates a new TypePositionFinder. */
    TypePositionFinder() {}

    /**
     * Returns the path and insertion position for a type annotation on the given tree.
     *
     * @param t a tree
     * @return the path and insertion position for a type annotation on the given tree
     */
    private ASTRecordAndPosition pathAndPos(JCTree t) {
      return new ASTRecordAndPosition(astRecord(t), t.pos);
    }

    /**
     * Returns the path and the given insertion position for a type annotation on the given tree.
     *
     * @param t a tree
     * @param i the value to return as the insertion position
     * @return the path and the given insertion position for a type annotation on the given tree
     */
    private ASTRecordAndPosition pathAndPos(JCTree t, int i) {
      return new ASTRecordAndPosition(astRecord(t), i);
    }

    /**
     * Returns the path and insertion position for a type annotation on the base type of {@code t}:
     * that is, on {@code t} with any package name, array brackets, and type arguments stripped off.
     *
     * @param t an expression for a type
     * @return the path and insertion position for a type annotation on the base type of {@code t}
     */
    private ASTRecordAndPosition getBaseTypePosition(JCTree t) {
      while (true) {
        switch (t.getKind()) {
          case IDENTIFIER, PRIMITIVE_TYPE -> {
            return pathAndPos(t);
          }
          case MEMBER_SELECT -> {
            JCTree exp = t;
            do { // locate pkg name, if any
              JCFieldAccess jfa = (JCFieldAccess) exp;
              exp = jfa.getExpression();
              if (jfa.sym.isStatic()) {
                return pathAndPos(
                    exp, getFirstInstanceAfter('.', TreePathUtil.getEndPosition(exp, tree)) + 1);
              }
            } while (exp instanceof JCFieldAccess
                && ((JCFieldAccess) exp).sym.getKind() != ElementKind.PACKAGE);
            if (exp != null) {
              if (exp instanceof IdentifierTree) {
                Symbol sym = ((JCIdent) exp).sym;
                if (!(sym.isStatic() || sym.getKind() == ElementKind.PACKAGE)) {
                  return pathAndPos(t, t.getStartPosition());
                }
              }
              t = exp;
            }
            return pathAndPos(
                t, getFirstInstanceAfter('.', TreePathUtil.getEndPosition(t, tree)) + 1);
          }
          case ARRAY_TYPE -> t = ((JCArrayTypeTree) t).elemtype;
          case PARAMETERIZED_TYPE -> {
            return pathAndPos(t, t.getStartPosition());
          }
          case EXTENDS_WILDCARD, SUPER_WILDCARD -> t = ((JCWildcard) t).inner;
          case UNBOUNDED_WILDCARD -> {
            // This is "?" as in "List<?>".  ((JCWildcard) t).inner is null.
            // There is nowhere to attach the annotation, so for now return
            // the "?" tree itself.
            return pathAndPos(t);
          }
          case ANNOTATED_TYPE ->
              // If this type already has annotations on it, get the underlying
              // type, without annotations.
              t = ((JCAnnotatedType) t).underlyingType;
          default ->
              throw new RuntimeException(
                  String.format(
                      "Unrecognized type (kind=%s, class=%s): %s", t.getKind(), t.getClass(), t));
        }
      }
    }

    @Override
    public ASTRecordAndPosition visitCompilationUnit(CompilationUnitTree node, Insertion ins) {
      dbug.debug("TypePositionFinder.visitCompilationUnit%n");
      JCCompilationUnit cu = (JCCompilationUnit) node;
      return new ASTRecordAndPosition(astRecord(node), cu.getStartPosition());
    }

    @Override
    public ASTRecordAndPosition visitClass(ClassTree node, Insertion ins) {
      dbug.debug("TypePositionFinder.visitClass%n");
      JCClassDecl cd = (JCClassDecl) node;
      JCTree t = cd.mods == null ? cd : cd.mods;
      return new ASTRecordAndPosition(astRecord(cd), t.getPreferredPosition());
    }

    // When a method is visited, it is visited for the receiver, not the
    // return value and not the declaration itself.
    @Override
    public ASTRecordAndPosition visitMethod(MethodTree node, Insertion ins) {
      dbug.debug("TypePositionFinder.visitMethod%n");
      super.visitMethod(node, ins);

      JCMethodDecl jcnode = (JCMethodDecl) node;
      JCVariableDecl jcvar = (JCVariableDecl) node.getReceiverParameter();
      if (jcvar != null) {
        return pathAndPos(jcvar);
      }

      int pos;
      ASTRecord astPath = astRecord(jcnode).extend(Tree.Kind.METHOD, ASTPath.PARAMETER, -1);

      if (node.getParameters().isEmpty()) {
        // no parameters; find first (uncommented) '(' after method name
        pos = findMethodName(jcnode);
        if (pos >= 0) {
          pos = getFirstInstanceAfter('(', pos);
        }
        if (++pos <= 0) {
          throw new RuntimeException("Couldn't find param opening paren for: " + jcnode);
        }
      } else {
        pos = ((JCTree) node.getParameters().get(0)).getStartPosition();
      }
      return new ASTRecordAndPosition(astPath, pos);
    }

    @Override
    public ASTRecordAndPosition visitVariable(VariableTree node, Insertion ins) {
      Name name = node.getName();
      JCVariableDecl jn = (JCVariableDecl) node;
      JCTree jt = jn.getType();
      Criteria criteria = ins.getCriteria();
      if (dbug.isEnabled()) {
        dbug.debug("TypePositionFinder.visitVariable: %s %s%n", jt, jt.getClass());
      }
      if (name != null && criteria.isOnFieldDeclaration()) {
        return new ASTRecordAndPosition(astRecord(node), jn.getStartPosition());
      }
      if (jt instanceof JCTypeApply jcTypeApply) {
        JCExpression type = jcTypeApply.clazz;
        return pathAndPos(type);
      }
      return new ASTRecordAndPosition(astRecord(node), jn.pos);
    }

    @Override
    public ASTRecordAndPosition visitNewClass(NewClassTree node, Insertion ins) {
      JCNewClass na = (JCNewClass) node;
      JCExpression className = na.clazz;
      // System.out.printf("classname %s (%s)%n", className, className.getClass());
      while (!(className instanceof IdentifierTree)) {
        if (className instanceof JCAnnotatedType) {
          className = ((JCAnnotatedType) className).underlyingType;
        } else if (className instanceof JCTypeApply) {
          className = ((JCTypeApply) className).clazz;
        } else if (className instanceof JCFieldAccess) {
          // This occurs for fully qualified names, e.g. "new java.lang.Object()".
          // I'm not quite sure why the field "selected" is taken, but "name" would
          // be a type mismatch. It seems to work, see NewPackage test case.
          className = ((JCFieldAccess) className).selected;
        } else {
          throw new Error(
              String.format(
                  "unrecognized JCNewClass.clazz (%s): %s%n"
                      + "   surrounding new class tree: %s%n",
                  className.getClass(), className, node));
        }
        // System.out.printf("classname %s (%s)%n", className, className.getClass());
      }

      return visitIdentifier((IdentifierTree) className, ins);
    }

    // There are three types of array initializers:
    //   /*style 1*/ String[] names1 = new String[12];
    //   /*style 2*/ String[] names2 = { "Alice", "Bob" };
    //   /*style 3*/ String[] names3 = new String[] { "Alice", "Bob" };
    // (Can the styles be combined?)
    //
    // For style 1, we can just find the location of the
    // dimensionality expression, and then locate the bracket before it.
    // For style 2, annotations are impossible.
    // For style 3, we need to count the brackets and get to the right one.
    //
    // The AST depth of the initializer is correct unless all arrays are
    // empty, in which case it is arbitrary.  This is legal:
    // String[][][][][] names4 = new String[][][][][] { { {} } };
    //
    // Array initializers can also be multi-dimensional, but this is not
    // relevant to us:
    //   int[][] pascalsTriangle = { { 1 }, { 1,1 }, { 1,2,1 } };
    //   int[][] pascalsTriangle = new int[][] { { 1 }, { 1,1 }, { 1,2,1 } };

    // structure stolen from javac's Pretty.java
    private int getDimsSize(JCExpression tree) {
      if (tree instanceof JCNewArray na) {
        if (!na.dims.isEmpty()) {
          // when not all dims are given, na.dims.size() gives wrong answer
          return arrayLevels(na.type);
        }
        if (na.elemtype != null) {
          return getDimsSize(na.elemtype) + 1;
        }
        assert na.elems != null;
        int maxDimsSize = 0;
        for (JCExpression elem : na.elems) {
          if (elem instanceof JCNewArray jcNewArray) {
            int elemDimsSize = getDimsSize(jcNewArray);
            maxDimsSize = Math.max(maxDimsSize, elemDimsSize);
          } else if (elem instanceof JCArrayTypeTree) {
            // Does this ever happen?  javac's Pretty.java handles it.
            System.out.printf("JCArrayTypeTree: %s%n", elem);
          }
        }
        return maxDimsSize + 1;
      } else if (tree instanceof JCAnnotatedType jcAnnotatedType) {
        return getDimsSize(jcAnnotatedType.underlyingType);
      } else if (tree instanceof JCArrayTypeTree jcArrayTypeTree) {
        return 1 + getDimsSize(jcArrayTypeTree.elemtype);
      } else {
        return 0;
      }
    }

    // Visit an expression of one of these forms:
    //   new int[5][10]
    //   new int[][] {...}
    //   { ... }            -- as in: String[] names2 = { "Alice", "Bob" };
    @Override
    public @Nullable ASTRecordAndPosition visitNewArray(NewArrayTree node, Insertion ins) {
      dbug.debug("TypePositionFinder.visitNewArray%n");
      JCNewArray na = (JCNewArray) node;
      GenericArrayLocationCriterion galc = ins.getCriteria().getGenericArrayLocation();
      ASTRecord rec = astRecord(node);
      ASTPath astPath = ins.getCriteria().getASTPath();
      String childSelector;
      // Invariant:  na.dims.isEmpty()  or  na.elems == null  (but not both)
      // If !na.dims.isEmpty(), na.elemtype is non-null.
      // If na.dims.isEmpty(), na.elemtype may be null or non-null.
      int dimsSize = getDimsSize(na);
      int dim = galc == null ? 0 : galc.getLocation().size();

      if (astPath == null) {
        astPath = astRecord(node).astPath.extendNewArray(dim);
        childSelector = ASTPath.TYPE;
      } else {
        ASTPath.ASTEntry lastEntry = null;
        int n = astPath.size();
        int i = n;
        // find matching node = last path entry w/kind NEW_ARRAY
        while (--i >= 0) {
          lastEntry = astPath.get(i);
          if (lastEntry.getTreeKind() == Tree.Kind.NEW_ARRAY) {
            break;
          }
        }
        assert i >= 0 : "no matching path entry (kind=NEW_ARRAY)";
        if (n > i + 1) {
          // find correct node further down and visit if present
          assert dim + 1 == dimsSize;
          Tree typeTree = na.elemtype;
          int j = i + dim + 1;
          while (--dim >= 0) {
            typeTree = ((ArrayTypeTree) typeTree).getType();
          }
          loop:
          while (j < n) {
            ASTPath.ASTEntry entry = astPath.get(j);
            switch (entry.getTreeKind()) {
              case ANNOTATED_TYPE -> {
                typeTree = ((AnnotatedTypeTree) typeTree).getUnderlyingType();
                continue; // no increment
              }
              case ARRAY_TYPE -> typeTree = ((ArrayTypeTree) typeTree).getType();
              case MEMBER_SELECT -> {
                if (typeTree instanceof JCFieldAccess jfa) {
                  typeTree = jfa.getExpression();
                  // if just a qualifier, don't increment loop counter
                  if (jfa.sym.getKind() == ElementKind.PACKAGE) {
                    continue;
                  }
                } else {
                  break loop;
                }
              }
              case PARAMETERIZED_TYPE -> {
                if (entry.childSelectorIs(ASTPath.TYPE_ARGUMENT)) {
                  int arg = entry.getArgument();
                  List<? extends Tree> typeArgs =
                      ((ParameterizedTypeTree) typeTree).getTypeArguments();
                  typeTree = typeArgs.get(arg);
                } else { // ASTPath.TYPE
                  typeTree = ((ParameterizedTypeTree) typeTree).getType();
                }
              }
              default -> {
                break loop;
              }
            }
            ++j;
          }
          if (j < n) {
            // sought node is absent, so return default; insertion can
            // be applied only as an inner of some TypedInsertion anyway
            return getBaseTypePosition(na);
          }
          return typeTree.accept(this, ins);
        }

        childSelector = lastEntry.getChildSelector();
        if (dim > 0 && ASTPath.TYPE.equals(childSelector)) {
          // rebuild path with current value of dim
          ASTPath newPath = ASTPath.empty();
          int j = 0;
          dim += lastEntry.getArgument();
          while (j < i) { // [0,i)
            newPath = newPath.extend(astPath.get(j));
            j++;
          }
          lastEntry = new ASTPath.ASTEntry(Tree.Kind.NEW_ARRAY, ASTPath.TYPE, dim); // i
          newPath = newPath.extend(lastEntry);
          while (j < n) { // [i,n)
            newPath = newPath.extend(astPath.get(j));
            j++;
          }
          astPath = newPath;
        } else {
          dim = lastEntry.getArgument();
        }
      }

      if (ASTPath.TYPE.equals(childSelector)) {
        if (na.toString().startsWith("{")) {
          if (ins.getKind() == Insertion.Kind.ANNOTATION) {
            TreePath parentPath = TreePath.getPath(tree, na).getParentPath();
            if (parentPath != null) {
              Tree parent = parentPath.getLeaf();
              if (parent instanceof VariableTree) {
                AnnotationInsertion ai = (AnnotationInsertion) ins;
                JCTree typeTree = ((JCVariableDecl) parent).getType();
                ai.setType(typeTree.toString());
                return new ASTRecordAndPosition(rec.replacePath(astPath), na.getStartPosition());
              }
            }
            System.err.println(
                "WARNING: array initializer "
                    + node
                    + " has no explicit type; skipping insertion "
                    + ins);
            return null;
          } else {
            return new ASTRecordAndPosition(rec.replacePath(astPath), na.getStartPosition());
          }
        }
        if (dim == dimsSize) {
          if (na.elemtype == null) {
            System.err.println(
                "WARNING: array initializer "
                    + node
                    + " has no explicit type; skipping insertion "
                    + ins);
            return null;
          }
          return getBaseTypePosition(na.elemtype);
        }
        if (!na.dims.isEmpty()) {
          int startPos = na.getStartPosition();
          int endPos = TreePathUtil.getEndPosition(na, tree);
          int pos = getNthInstanceInRange('[', startPos, endPos, dim + 1);
          return new ASTRecordAndPosition(rec.replacePath(astPath), pos);
        }
        // In a situation like
        //   node=new String[][][][][] {{{}}}
        // Also see Pretty.printBrackets.
        if (dim == 0) {
          if (na.elemtype == null) {
            return new ASTRecordAndPosition(rec.replacePath(astPath), na.getStartPosition());
          }
          // na.elemtype.getPreferredPosition(); seems to be at the end,
          //  after the brackets.
          // na.elemtype.getStartPosition(); is before the type name itself.
          int startPos = na.elemtype.getStartPosition();
          return new ASTRecordAndPosition(
              rec.replacePath(astPath), getFirstInstanceAfter('[', startPos + 1));
        } else if (dim == dimsSize) {
          return new ASTRecordAndPosition(
              rec.replacePath(astPath), na.getType().pos().getStartPosition());
        } else {
          JCArrayTypeTree jcatt = (JCArrayTypeTree) na.elemtype;
          for (int i = 1; i < dim; i++) {
            JCTree elem = jcatt.elemtype;
            if (elem.hasTag(JCTree.Tag.ANNOTATED_TYPE)) {
              elem = ((JCAnnotatedType) elem).underlyingType;
            }
            assert elem.hasTag(JCTree.Tag.TYPEARRAY);
            jcatt = (JCArrayTypeTree) elem;
          }
          return new ASTRecordAndPosition(
              rec.replacePath(astPath), jcatt.pos().getPreferredPosition());
        }
      } else if (ASTPath.DIMENSION.equals(childSelector)) {
        List<JCExpression> inits = na.getInitializers();
        if (dim < inits.size()) {
          JCExpression expr = inits.get(dim);
          return new ASTRecordAndPosition(astRecord(expr), expr.getStartPosition());
        }
        return null;
      } else if (ASTPath.INITIALIZER.equals(childSelector)) {
        JCExpression expr = na.getDimensions().get(dim);
        return new ASTRecordAndPosition(astRecord(expr), expr.getStartPosition());
      } else {
        assert false
            : "Unexpected child selector in AST path: "
                + (childSelector == null
                    ? "null"
                    : String.format("[%s] \"%s\"", childSelector.getClass(), childSelector));
        return null;
      }
    }

    @Override
    public ASTRecordAndPosition visitMemberSelect(MemberSelectTree node, Insertion ins) {
      dbug.debug("TypePositionFinder.visitMemberSelect(%s)%n", node);
      JCFieldAccess raw = (JCFieldAccess) node;
      return new ASTRecordAndPosition(
          astRecord(node), TreePathUtil.getEndPosition(raw, tree) - raw.name.length());
    }

    @Override
    public ASTRecordAndPosition visitIdentifier(IdentifierTree node, Insertion ins) {
      dbug.debug("TypePositionFinder.visitIdentifier(%s)%n", node);
      // for arrays, need to indent inside array, not right before type
      @NonNull ASTRecord rec = ASTIndex.indexOf(tree).get(node);
      ASTPath astPath = ins.getCriteria().getASTPath();
      Tree parent = parent(node);
      Integer i = null;
      JCIdent jcnode = (JCIdent) node;

      // ASTPathEntry.type _n_ is a special case because it does not
      // correspond to a node in the AST.
      if (parent instanceof NewArrayTree) {
        ASTPath.ASTEntry entry;
        dbug.debug("TypePositionFinder.visitIdentifier: recognized array%n");
        if (astPath == null) {
          entry = new ASTPath.ASTEntry(Tree.Kind.NEW_ARRAY, ASTPath.TYPE, 0);
          astPath = astRecord(parent).extend(entry).astPath;
        } else {
          entry = astPath.get(astPath.size() - 1); // kind is NewArray
        }
        if (entry.childSelectorIs(ASTPath.TYPE)) {
          int n = entry.getArgument();
          i = jcnode.getStartPosition();
          if (n < getDimsSize((JCExpression) parent)) { // else n == #dims
            i =
                getNthInstanceInRange(
                    '[', i, TreePathUtil.getEndPosition(((JCNewArray) parent), tree), n + 1);
          }
        }
        if (i == null) {
          i = TreePathUtil.getEndPosition(jcnode, tree);
        }
      } else if (parent instanceof NewClassTree) {
        dbug.debug("TypePositionFinder.visitIdentifier: recognized class%n");
        JCNewClass nc = (JCNewClass) parent;
        if (dbug.isEnabled()) {
          dbug.debug(
              "TypePositionFinder.visitIdentifier: clazz %s (%d) constructor %s%n",
              nc.clazz, nc.clazz.getPreferredPosition(), nc.constructor);
        }
        i = nc.clazz.getPreferredPosition();
        if (astPath == null) {
          astPath = astRecord(node).astPath;
        }
      } else {
        ASTRecord astRecord = astRecord(node);
        astPath = astRecord.astPath;
        i = ((JCIdent) node).pos;
      }

      if (dbug.isEnabled()) {
        dbug.debug(
            "visitIdentifier(%s) => %d where parent (%s) = %s%n",
            node, i, parent.getClass(), parent);
      }
      return new ASTRecordAndPosition(rec.replacePath(astPath), i);
    }

    @Override
    public ASTRecordAndPosition visitPrimitiveType(PrimitiveTypeTree node, Insertion ins) {
      dbug.debug("TypePositionFinder.visitPrimitiveType(%s)%n", node);
      return pathAndPos((JCTree) node);
    }

    /**
     * Returns the number of array levels that are in the given array type tree, or 0 if the given
     * node is not an array type tree.
     */
    private int arrayLevels(com.sun.tools.javac.code.Type t) {
      return t.accept(
          new Types.SimpleVisitor<Integer, Integer>() {
            @Override
            public Integer visitArrayType(com.sun.tools.javac.code.Type.ArrayType t, Integer i) {
              return t.elemtype.accept(this, i + 1);
            }

            @Override
            public Integer visitType(com.sun.tools.javac.code.Type t, Integer i) {
              return i;
            }
          },
          0);
    }

    /**
     * Returns the number of array levels in the given tree, which can be 0.
     *
     * @param node a tree
     * @return the number of array levels in the given tree
     */
    private int arrayLevels(Tree node) {
      int result = 0;
      while (node instanceof ArrayTypeTree) {
        result++;
        node = ((ArrayTypeTree) node).getType();
      }
      return result;
    }

    private JCTree arrayContentType(JCArrayTypeTree att) {
      JCTree node = att;
      do {
        node = ((JCArrayTypeTree) node).getType();
      } while (node instanceof ArrayTypeTree);
      return node;
    }

    private ArrayTypeTree largestContainingArray(Tree node) {
      TreePath p = getPath(node);
      Tree result = TreeFinder.largestContainingArray(p).getLeaf();
      assert result instanceof ArrayTypeTree;
      return (ArrayTypeTree) result;
    }

    @Override
    public ASTRecordAndPosition visitArrayType(ArrayTypeTree node, Insertion ins) {
      dbug.debug("TypePositionFinder.visitArrayType(%s)%n", node);
      JCArrayTypeTree att = (JCArrayTypeTree) node;
      if (dbug.isEnabled()) {
        dbug.debug(
            "TypePositionFinder.visitArrayType(%s) preferred = %s%n",
            node, att.getPreferredPosition());
      }
      // If the code has a type like "String[][][]", then this gets called
      // three times:  for String[][][], String[][], and String[]
      // respectively.  For each of the three, call String[][][] "largest".
      ArrayTypeTree largest = largestContainingArray(node);
      int largestLevels = arrayLevels(largest);
      int levels = arrayLevels(node);
      int start = arrayContentType(att).getPreferredPosition() + 1;
      int end = TreePathUtil.getEndPosition(att, tree);
      int pos = arrayInsertPos(start, end);

      dbug.debug("  levels=%d largestLevels=%d%n", levels, largestLevels);
      for (int i = levels; i < largestLevels; i++) {
        pos = getFirstInstanceAfter('[', pos + 1);
        dbug.debug("  pos %d at i=%d%n", pos, i);
      }
      return new ASTRecordAndPosition(astRecord(node), pos);
    }

    /**
     * Returns the position in source code where the annotation is to be inserted.
     *
     * @param start beginning of range to be matched
     * @param end end of range to be matched
     * @return position for annotation insertion
     */
    private int arrayInsertPos(int start, int end) {
      try {
        CharSequence s = tree.getSourceFile().getCharContent(true);
        int pos = getNthInstanceInRange('[', start, end, 1);

        if (pos < 0) {
          // no "[", so check for "..."
          @Regex(1) String regex = "(?:(?:\\.\\.?)?" + otherThan('.') + ")*(\\.\\.\\.)";
          Pattern p = Pattern.compile(regex, Pattern.MULTILINE);
          @Regex(1) Matcher m = p.matcher(s);
          m.region(start, end);

          if (m.find()) {
            pos = m.start(1);
          }
          if (pos < 0) { // should never happen
            throw new RuntimeException("no \"[\" or \"...\" in array type");
          }
        }
        return pos;
      } catch (IOException e) {
        throw new RuntimeException(e);
      }
    }

    @Override
    public ASTRecordAndPosition visitParameterizedType(ParameterizedTypeTree node, Insertion ins) {
      Tree parent = parent(node);
      dbug.debug("TypePositionFinder.visitParameterizedType %s parent=%s%n", node, parent);
      Integer pos = getBaseTypePosition(((JCTypeApply) node).getType()).pos();
      return new ASTRecordAndPosition(astRecord(node), pos);
    }

    @Override
    public ASTRecordAndPosition visitTypeParameter(TypeParameterTree node, Insertion ins) {
      JCTypeParameter tp = (JCTypeParameter) node;
      return new ASTRecordAndPosition(astRecord(node), tp.getStartPosition());
    }

    @Override
    public ASTRecordAndPosition visitWildcard(WildcardTree node, Insertion ins) {
      JCWildcard wc = (JCWildcard) node;
      return new ASTRecordAndPosition(astRecord(node), wc.getStartPosition());
    }
  }

  /**
   * Determines the insertion position for declaration annotations on various elements. For
   * instance, method declaration annotations should be placed before all the other modifiers and
   * annotations.
   */
  private static final class DeclarationPositionFinder extends TreeScanner<Integer, Void> {

    /** Creates a new DeclarationPositionFinder. */
    DeclarationPositionFinder() {}

    @Override
    public Integer visitCompilationUnit(CompilationUnitTree node, Void p) {
      JCCompilationUnit cu = (JCCompilationUnit) node;
      return cu.getStartPosition();
    }

    @Override
    public Integer visitClass(ClassTree node, Void p) {
      JCClassDecl cd = (JCClassDecl) node;
      int result = -1;
      if (cd.mods != null && (cd.mods.flags != 0 || !cd.mods.annotations.isEmpty())) {
        result = cd.mods.getPreferredPosition();
      }
      if (result < 0) {
        result = cd.getPreferredPosition();
      }
      assert result >= 0 || cd.name.isEmpty()
          : String.format("%d %d %d%n", cd.getStartPosition(), cd.getPreferredPosition(), cd.pos);
      return result;
    }

    // When a method is visited, it is visited for the declaration itself.
    @Override
    public Integer visitMethod(MethodTree node, Void p) {
      super.visitMethod(node, null);

      // System.out.printf("DeclarationPositionFinder.visitMethod()%n");

      ModifiersTree mt = node.getModifiers();

      // actually List<JCAnnotation>.
      List<? extends AnnotationTree> annos = mt.getAnnotations();
      // Set<Modifier> flags = mt.getFlags();

      JCTree before;
      if (annos.size() > 1) {
        before = (JCAnnotation) annos.get(0);
      } else if (node.getReturnType() != null) {
        before = (JCTree) node.getReturnType();
      } else {
        // if we're a constructor, we have null return type, so we use the constructor's position
        // rather than the return type's position
        before = (JCTree) node;
      }
      int declPos = before.getStartPosition();

      // There is no source code location information for Modifiers, so
      // cannot iterate through the modifiers.  But we don't have to.
      int modsPos = ((JCModifiers) mt).pos().getStartPosition();
      if (modsPos != Position.NOPOS) {
        declPos = Math.min(declPos, modsPos);
      }

      return declPos;
    }
  }

  /**
   * A source position at which to insert text, and the AST path to the tree at that position.
   *
   * @param pos a source position
   * @param astPath the AST path to the tree at {@code pos}, or null if there is none
   */
  public record PositionAndASTPath(int pos, @Nullable ASTPath astPath) {}

  /** Finds the position at which to insert a type annotation. */
  private final TypePositionFinder tpf;

  /** Finds the position at which to insert a declaration annotation. */
  private final DeclarationPositionFinder dpf;

  /** The source tree that is being searched. */
  private final JCCompilationUnit tree;

  /** The insertions, indexed by the position at which to insert them. */
  private final SetMultimap<PositionAndASTPath, Insertion> insertions;

  /** The insertions, indexed by the AST record of the tree to insert them on. */
  private final SetMultimap<ASTRecord, Insertion> astInsertions;

  /**
   * Creates a {@code TreeFinder} from a source tree.
   *
   * @param tree the source tree to search
   */
  public TreeFinder(JCCompilationUnit tree) {
    this.tree = tree;
    this.insertions = LinkedHashMultimap.create();
    this.astInsertions = LinkedHashMultimap.create();
    this.tpf = new TypePositionFinder();
    this.dpf = new DeclarationPositionFinder();
  }

  // which nodes are possible insertion sites
  boolean handled(Tree node) {
    return switch (node.getKind()) {
      case ANNOTATION,
          ARRAY_TYPE,
          CLASS,
          COMPILATION_UNIT,
          ENUM,
          EXPRESSION_STATEMENT,
          EXTENDS_WILDCARD,
          IDENTIFIER,
          INTERFACE,
          METHOD,
          NEW_ARRAY,
          NEW_CLASS,
          PARAMETERIZED_TYPE,
          PRIMITIVE_TYPE,
          SUPER_WILDCARD,
          TYPE_PARAMETER,
          UNBOUNDED_WILDCARD,
          VARIABLE ->
          true;
      default -> node instanceof ExpressionTree;
    };
  }

  /**
   * Determines if the last {@link TypePathEntry} in the given list is a {@link
   * TypePath#WILDCARD_BOUND}.
   *
   * @param location the list to check
   * @return {@code true} if the last {@link TypePathEntry} is a {@link TypePath#WILDCARD_BOUND},
   *     {@code false} otherwise
   */
  private boolean wildcardLast(List<TypePathEntry> location) {
    return location.get(location.size() - 1).step == TypePath.WILDCARD_BOUND;
  }

  /**
   * Scans this tree, using the list of insertions to generate the source position to insertion text
   * mapping. Insertions are removed from the list when positions are found for them. Thus, they are
   * inserted at the first location (the leftmost highest in the tree) that they match.
   *
   * <p>When a match is found, this routine removes the insertion from p and adds it to the
   * insertions map as a value, with a key that is a pair. On return, p contains only the insertions
   * for which no match was found.
   *
   * @param node AST node being considered for annotation insertions
   * @param p list of insertions not yet placed
   */
  @Override
  @SuppressWarnings("interning:not.interned") // reference equality check in assertion
  public Void scan(Tree node, @Shrinkable @IteratorPolyMod List<Insertion> p) {
    if (node == null || p.isEmpty()) {
      return null;
    }

    if (dbug.isEnabled()) {
      dbug.debug(
          "TreeFinder.scan(kind=%s, %d insertions): %s%n",
          node.getKind(), p.size(), Main.treeToString(node));
    }
    if (Main.temporaryDebug) {
      new Error("backtrace at TreeFinder.scan()").printStackTrace();
    }
    if (!handled(node)) {
      if (dbug.isEnabled()) {
        dbug.debug(
            "TreeFinder.scan(%s) skipping, unhandled: %s%n",
            node.getClass(), Main.treeToString(node));
      }
      // nothing to do
      return super.scan(node, p);
    }

    TreePath path = getPath(node);
    assert path == null || path.getLeaf() == node
        : String.format("Mismatch: '%s' '%s' '%s'%n", path, path.getLeaf(), node);

    // To avoid annotating existing annotations right before
    // the element you wish to annotate, skip anything inside of
    // an annotation.
    if (path != null) {
      for (Tree t : path) {
        if (t instanceof ParameterizedTypeTree) {
          // We started with something within a parameterized type and
          // should not look for any further annotations.
          // TODO: does this work on multiple nested levels?
          break;
        }
        if (t.getKind() == Tree.Kind.ANNOTATION) {
          return super.scan(node, p);
        }
      }
    }

    if (dbug.isEnabled()) {
      dbug.debug("Considering %d insertions.%n", p.size());
    }
    for (Iterator<Insertion> it = p.iterator(); it.hasNext(); ) {
      Insertion i = it.next();
      if (dbug.isEnabled()) {
        dbug.debug("Considering insertion at tree:%n");
        dbug.debug("  Insertion: %s%n", i);
        dbug.debug("  At tree: %s%n", Main.firstLine(node.toString()));
        dbug.debug("  Tree info: %s%n", node.getClass());
      }
      if (i.isInserted()) {
        // Skip this insertion if it has already been inserted. See
        // the ReceiverInsertion class for details.
        dbug.debug("  ... insertion already inserted%n");
        it.remove();
        continue;
      }
      if (!i.getCriteria().isSatisfiedBy(path, node)) {
        dbug.debug("  ... insertion not satisfied%n");
        continue;
      } else {
        if (dbug.isEnabled()) {
          dbug.debug("  ... insertion satisfied!%n");
          dbug.debug("    At tree: %s%n", Main.firstLine(node.toString()));
          dbug.debug("    Tree info: %s%n", node.getClass());
        }

        ASTPath astPath = i.getCriteria().getASTPath();
        if (dbug.isEnabled()) {
          dbug.debug(
              "    astPath = %s [%s]%n", astPath, (astPath == null) ? null : astPath.getClass());
        }

        // If the annotation is not applicable to this location, then
        // continue looking elsewhere for a match.
        // This is a hack, because the design of Criteria is broken.
        if (i.getKind() == Insertion.Kind.ANNOTATION) {
          AnnotationDef adef = ((AnnotationInsertion) i).getAnnotation().def();
          boolean isTypeAnnotation = adef.isTypeAnnotation();

          switch (node.getKind()) {
            case NEW_CLASS -> {
              if (!isTypeAnnotation) {
                continue;
              }
            }
            case IDENTIFIER -> {
              Tree parent = parent(node);
              Tree.Kind parentKind = parent.getKind();
              if (parentKind == Tree.Kind.NEW_CLASS) {
                continue;
              }
              IdentifierTree id = (IdentifierTree) node;
              if (id.getName().contentEquals("this")) {
                continue;
              }
            }
            default -> {
              // TODO: make this switch statement exhaustive and check each case.
            }
          }
        }

        // These method calls may side-effect modify the insertion i.
        Integer pos =
            astPath == null
                ? findPosition(path, i)
                : Main.convert_jaifs
                    ? null // already in correct form
                    : findPositionByASTPath(astPath, path, i);
        if (pos != null) {
          if (dbug.isEnabled()) {
            dbug.debug(
                "  ... satisfied! at %d for node of type %s: %s%n",
                pos, node.getClass(), Main.treeToString(node));
          }
          insertions.put(new PositionAndASTPath(pos, astPath), i);
        }
      }
      it.remove();
    }
    return super.scan(node, p);
  }

  /**
   * Returns the insertion position for an Insertion whose criteria matched the given TreePath.
   *
   * @param path a path
   * @param i an insertion that matches the path
   * @return the insertion position, or null (in which case an error is also logged)
   */
  @Nullable Integer findPosition(TreePath path, Insertion i) {
    Tree node = path.getLeaf();
    try {
      // As per the type annotations specification, receiver parameters are not allowed
      // on method declarations of anonymous inner classes.
      if (i.getCriteria().isOnReceiver()
          && path.getParentPath().getParentPath().getLeaf() instanceof NewClassTree) {
        warn.debug(
            "WARNING: Cannot insert a receiver parameter "
                + "on a method declaration of an anonymous inner class.  "
                + "This insertion will be skipped.%n    Insertion: %s%n",
            i);
        return null;
      }

      // The class has no extends clause, so the annotation cannot already be present on it.
      if (TreePathUtil.hasClassKind(node)
          && i.getCriteria().isOnTypeDeclarationExtendsClause()
          && ((ClassTree) node).getExtendsClause() == null) {
        return implicitClassBoundPosition((JCClassDecl) node, i);
      }

      // TODO: Find a more fine-grained replacement for the 2nd conjunct below.
      // The real issue is whether the insertion will add non-annotation code,
      // which is only sometimes the case for a TypedInsertion.
      if (alreadyPresent(path, i) && !(i instanceof TypedInsertion)) {
        // Don't insert a duplicate if this particular annotation is already
        // present at this location.
        return null;
      }

      if (i.getKind() == Insertion.Kind.CONSTRUCTOR) {
        ConstructorInsertion cons = (ConstructorInsertion) i;
        if (node instanceof MethodTree) {
          JCMethodDecl method = (JCMethodDecl) node;
          // TODO: account for the following situation in matching phase instead
          if (method.sym.owner.isAnonymous()) {
            return null;
          }
          if ((method.mods.flags & Flags.GENERATEDCONSTR) != 0) {
            addConstructor(path, cons, method);
          } else {
            cons.setAnnotationsOnly(true);
            cons.setInserted(true);
            i = cons.getReceiverInsertion();
            if (i == null) {
              return null;
            }
          }
        } else {
          cons.setAnnotationsOnly(true);
        }
      }

      if (i.getKind() == Insertion.Kind.RECEIVER && node instanceof MethodTree method) {
        ReceiverInsertion receiver = (ReceiverInsertion) i;
        VariableTree rcv = method.getReceiverParameter();

        if (rcv == null) {
          addReceiverType(path, receiver, method);
        }
      }

      if (i.getKind() == Insertion.Kind.NEW && node instanceof NewArrayTree newArray) {
        NewInsertion neu = (NewInsertion) i;

        if (newArray.toString().startsWith("{")) {
          addNewType(neu, newArray);
        }
      }

      // If this is a method, then it might have been selected because of
      // the receiver, or because of the return value.  Distinguish those.
      // One way would be to set a global variable here.  Another would be
      // to look for a particular different node.  I will do the latter.
      Integer pos;

      // The insertion location is at or below the matched location
      // in the source tree.  For example, a receiver annotation
      // matches on the method and inserts on the (possibly newly
      // created) receiver.
      Map<Tree, ASTRecord> astIndex = ASTIndex.indexOf(tree);
      ASTRecord insertRecord = astIndex.get(node);
      if (dbug.isEnabled()) {
        dbug.debug("TreeFinder.scan: node=%s%n  criteria=%s%n", node, i.getCriteria());
      }

      if (node instanceof MethodTree && i.getCriteria().isOnReturnType()) {
        JCMethodDecl jcnode = (JCMethodDecl) node;
        Tree returnType = jcnode.getReturnType();
        insertRecord = insertRecord.extend(Tree.Kind.METHOD, ASTPath.TYPE);
        if (returnType == null) {
          // find constructor name instead
          pos = findMethodName(jcnode);
          if (pos < 0) { // skip -- inserted w/generated constructor
            return null;
          }
          if (dbug.isEnabled()) {
            dbug.debug("pos=%d at constructor name: %s%n", pos, jcnode.sym.toString());
          }
        } else {
          ASTRecordAndPosition pair = tpf.scan(returnType, i);
          insertRecord = pair.astRecord();
          pos = pair.pos();
          assert handled(node);
          if (dbug.isEnabled()) {
            dbug.debug("pos=%d at return type node: %s%n", pos, returnType.getClass());
          }
        }
      } else if ((node instanceof TypeParameterTree tpt
              && i.getCriteria().onBoundZero()
              && (tpt.getBounds().isEmpty()
                  || ((JCExpression) tpt.getBounds().get(0)).type.tsym.isInterface()))
          || (node instanceof WildcardTree wct
              && wct.getBound() == null
              && wildcardLast(i.getCriteria().getGenericArrayLocation().getLocation()))) {
        ASTRecordAndPosition pair = tpf.scan(node, i);
        insertRecord = pair.astRecord();
        pos = pair.pos();

        if (i.getKind() == Insertion.Kind.ANNOTATION) {
          if (node instanceof TypeParameterTree tpt2 && !tpt2.getBounds().isEmpty()) {
            Tree bound = tpt2.getBounds().get(0);
            pos = ((JCExpression) bound).getStartPosition();
            ((AnnotationInsertion) i).setGenerateBound(true);
          } else {
            int limit = TreePathUtil.getEndPosition(parent(node), tree);
            Integer nextpos1 = getNthInstanceInRange(',', pos + 1, limit, 1);
            Integer nextpos2 = getNthInstanceInRange('>', pos + 1, limit, 1);
            pos = (nextpos1 != Position.NOPOS && nextpos1 < nextpos2) ? nextpos1 : nextpos2;
            ((AnnotationInsertion) i).setGenerateExtends(true);
          }
        }
      } else if (i.getKind() == Insertion.Kind.CAST) {
        Type t = ((CastInsertion) i).getType();
        JCTree jcTree = (JCTree) node;
        pos = jcTree.getStartPosition();
        if (t.getKind() == Type.Kind.DECLARED) {
          DeclaredType dt = (DeclaredType) t;
          if (dt.getName().isEmpty()) {
            dt.setName(jcTree.type instanceof NullType ? "Object" : jcTree.type.toString());
          }
        }
      } else if (i.getKind() == Insertion.Kind.CLOSE_PARENTHESIS) {
        JCTree jcTree = (JCTree) node;
        pos = TreePathUtil.getEndPosition(jcTree, tree);
      } else {
        boolean typeScan = true;
        if (node instanceof MethodTree) {
          // looking for the receiver or the declaration
          typeScan = i.getCriteria().isOnReceiver();
        } else if (TreePathUtil.hasClassKind(node)) { // ClassTree
          typeScan = !i.isSeparateLine(); // hacky check
        }
        if (typeScan) {
          // looking for the type
          if (dbug.isEnabled()) {
            dbug.debug("Calling tpf.scan(%s: %s, %s)%n", node.getClass(), node, i);
          }
          ASTRecordAndPosition pair = tpf.scan(node, i);
          insertRecord = pair.astRecord();
          pos = pair.pos();
          assert handled(node);
          if (dbug.isEnabled()) {
            dbug.debug(
                "pos=%d (insertRecord=%s) at type: %s (%s)%n",
                pos, insertRecord, node.toString(), node.getClass());
          }
        } else if (node instanceof MethodTree
            && i.getKind() == Insertion.Kind.CONSTRUCTOR
            && (((JCMethodDecl) node).mods.flags & Flags.GENERATEDCONSTR) != 0) {
          Tree parent = path.getParentPath().getLeaf();
          pos = TreePathUtil.getEndPosition(parent, tree) - 1;
          insertRecord = null; // TODO
        } else {
          // looking for the declaration
          pos = dpf.scan(node, null);
          insertRecord = astRecord(node);
          if (dbug.isEnabled()) {
            dbug.debug("pos=%s at declaration: %s%n", pos, node.getClass());
          }
        }
      }

      if (pos != null) {
        assert pos >= 0
            : String.format(
                "pos: %s%nnode: %s%ninsertion: %s%n",
                pos, node == null ? "null" : String.format("[%s] %s", node.getClass(), node), i);
        astInsertions.put(insertRecord, i);
      }
      return pos;
    } catch (Throwable e) {
      reportInsertionError(i, e);
      return null;
    }
  }

  /**
   * Returns the insertion position for an Insertion whose criteria (including one for the ASTPath)
   * matched the given TreePath.
   *
   * @param astPath an AST path
   * @param path a tree path
   * @param i an insertion that matches the path
   * @return the insertion position, or null (in which case an error is also logged)
   */
  @Nullable Integer findPositionByASTPath(ASTPath astPath, TreePath path, Insertion i) {
    Tree node = path.getLeaf();
    try {
      ASTPath.ASTEntry entry = astPath.getLast();
      // As per the type annotations specification, receiver parameters are not allowed
      // on method declarations of anonymous inner classes.
      if (entry.getTreeKind() == Tree.Kind.METHOD
          && entry.childSelectorIs(ASTPath.PARAMETER)
          && entry.getArgument() == -1
          && path.getParentPath().getParentPath().getLeaf() instanceof NewClassTree) {
        warn.debug(
            "WARNING: Cannot insert a receiver parameter "
                + "on a method declaration of an anonymous inner class.  "
                + "This insertion will be skipped.%n    Insertion: %s%n",
            i);
        return null;
      }

      // The class has no extends clause, so the annotation cannot already be present on it.
      if (TreePathUtil.hasClassKind(node)
          && entry.childSelectorIs(ASTPath.BOUND)
          && entry.getArgument() < 0
          && ((ClassTree) node).getExtendsClause() == null) {
        return implicitClassBoundPosition((JCClassDecl) node, i);
      }

      if (alreadyPresent(path, i)) {
        // Don't insert a duplicate if this particular annotation is already
        // present at this location.
        return null;
      }

      if (i.getKind() == Insertion.Kind.CONSTRUCTOR) {
        ConstructorInsertion cons = (ConstructorInsertion) i;

        if (node instanceof MethodTree) {
          JCMethodDecl method = (JCMethodDecl) node;
          if ((method.mods.flags & Flags.GENERATEDCONSTR) != 0) {
            addConstructor(path, cons, method);
          } else {
            cons.setAnnotationsOnly(true);
            cons.setInserted(true);
            i = cons.getReceiverInsertion();
            if (i == null) {
              return null;
            }
          }
        } else {
          cons.setAnnotationsOnly(true);
        }
      }

      if (i.getKind() == Insertion.Kind.RECEIVER && node instanceof MethodTree method) {
        ReceiverInsertion receiver = (ReceiverInsertion) i;

        if (method.getReceiverParameter() == null) {
          addReceiverType(path, receiver, method);
        }
      }

      if (i.getKind() == Insertion.Kind.NEW && node instanceof NewArrayTree newArray) {
        NewInsertion neu = (NewInsertion) i;

        if (newArray.toString().startsWith("{")) {
          addNewType(neu, newArray);
        }
      }

      // If this is a method, then it might have been selected because of
      // the receiver, or because of the return value.  Distinguish those.
      // One way would be to set a global variable here.  Another would be
      // to look for a particular different node.  I will do the latter.
      Integer pos;

      // The insertion location is at or below the matched location
      // in the source tree.  For example, a receiver annotation
      // matches on the method and inserts on the (possibly newly
      // created) receiver.
      ASTRecord insertRecord = astRecord(node);
      if (dbug.isEnabled()) {
        dbug.debug("TreeFinder.scan: node=%s%n  criteria=%s%n", node, i.getCriteria());
      }

      if (node instanceof MethodTree
          && i.getCriteria().isOnMethod("<init>()V")
          && entry.childSelectorIs(ASTPath.PARAMETER)
          && entry.getArgument() < 0) {
        if (i.getKind() != Insertion.Kind.CONSTRUCTOR) {
          return null;
        }
        Tree parent = path.getParentPath().getLeaf();
        insertRecord = insertRecord.extend(Tree.Kind.METHOD, ASTPath.PARAMETER, -1);
        pos = TreePathUtil.getEndPosition(parent, tree) - 1;
      } else if (node instanceof MethodTree && entry.childSelectorIs(ASTPath.TYPE)) {
        JCMethodDecl jcnode = (JCMethodDecl) node;
        Tree returnType = jcnode.getReturnType();
        insertRecord = insertRecord.extend(Tree.Kind.METHOD, ASTPath.TYPE);
        if (returnType == null) {
          // find constructor name instead
          pos = findMethodName(jcnode);
          if (pos < 0) { // skip -- inserted w/generated constructor
            return null;
          }
          if (dbug.isEnabled()) {
            dbug.debug("pos=%d at constructor name: %s%n", pos, jcnode.sym.toString());
          }
        } else {
          ASTRecordAndPosition pair = tpf.scan(returnType, i);
          insertRecord = pair.astRecord();
          pos = pair.pos();
          assert handled(node);
          if (dbug.isEnabled()) {
            dbug.debug("pos=%d at return type node: %s%n", pos, returnType.getClass());
          }
        }
      } else if ((node instanceof TypeParameterTree
              && entry.getTreeKind() == Tree.Kind.TYPE_PARAMETER // TypeParameter.bound
              && (((TypeParameterTree) node).getBounds().isEmpty()
                  || ((JCExpression) ((TypeParameterTree) node).getBounds().get(0))
                      .type.tsym.isInterface()))
          || (ASTPath.isWildcard(node.getKind())
              && (entry.getTreeKind() == Tree.Kind.TYPE_PARAMETER
                  || ASTPath.isWildcard(entry.getTreeKind()))
              && entry.childSelectorIs(ASTPath.BOUND)
              && (!entry.hasArgument() || entry.getArgument() == 0))) {
        ASTRecordAndPosition pair = tpf.scan(node, i);
        insertRecord = pair.astRecord();
        pos = pair.pos();

        if (i.getKind() == Insertion.Kind.ANNOTATION) {
          if (node instanceof TypeParameterTree
              && !((TypeParameterTree) node).getBounds().isEmpty()) {
            Tree bound = ((TypeParameterTree) node).getBounds().get(0);
            pos = ((JCExpression) bound).getStartPosition();
            ((AnnotationInsertion) i).setGenerateBound(true);
          } else {
            int limit = TreePathUtil.getEndPosition(parent(node), tree);
            Integer nextpos1 = getNthInstanceInRange(',', pos + 1, limit, 1);
            Integer nextpos2 = getNthInstanceInRange('>', pos + 1, limit, 1);
            pos = (nextpos1 != Position.NOPOS && nextpos1 < nextpos2) ? nextpos1 : nextpos2;
            ((AnnotationInsertion) i).setGenerateExtends(true);
          }
        }
      } else if (i.getKind() == Insertion.Kind.CAST) {
        Type t = ((CastInsertion) i).getType();
        JCTree jcTree = (JCTree) node;
        if (jcTree instanceof VariableTree
            && !astPath.isEmpty()
            && astPath.getLast().childSelectorIs(ASTPath.INITIALIZER)) {
          node = ((JCVariableDecl) node).getInitializer();
          if (node == null) {
            return null;
          }
          jcTree = (JCTree) node;
        }
        pos = jcTree.getStartPosition();
        if (t.getKind() == Type.Kind.DECLARED) {
          DeclaredType dt = (DeclaredType) t;
          if (dt.getName().isEmpty()) {
            if (jcTree.type instanceof NullType) {
              dt.setName("Object");
            } else {
              t = Insertions.TypeTree.javacTypeToType(jcTree.type);
              t.setAnnotations(dt.getAnnotations());
              ((CastInsertion) i).setType(t);
            }
          }
        }
      } else if (i.getKind() == Insertion.Kind.CLOSE_PARENTHESIS) {
        JCTree jcTree = (JCTree) node;
        if (jcTree instanceof VariableTree
            && !astPath.isEmpty()
            && astPath.getLast().childSelectorIs(ASTPath.INITIALIZER)) {
          node = ((JCVariableDecl) node).getInitializer();
          if (node == null) {
            return null;
          }
          jcTree = (JCTree) node;
        }
        pos = TreePathUtil.getEndPosition(jcTree, tree);
      } else {
        boolean typeScan = true;
        if (node instanceof MethodTree) {
          // looking for the receiver or the declaration
          typeScan = IndexFileSpecification.isOnReceiver(i.getCriteria());
        } else if (node.getKind() == Tree.Kind.CLASS) { // ClassTree
          typeScan = !i.isSeparateLine(); // hacky check
        }
        if (typeScan) {
          // looking for the type
          if (dbug.isEnabled()) {
            dbug.debug("Calling tpf.scan(%s: %s)%n", node.getClass(), node);
          }
          ASTRecordAndPosition pair = tpf.scan(node, i);
          insertRecord = pair.astRecord();
          pos = pair.pos();
          assert handled(node);
          if (dbug.isEnabled()) {
            dbug.debug("pos=%d at type: %s (%s)%n", pos, node.toString(), node.getClass());
          }
        } else if (node instanceof MethodTree
            && i.getKind() == Insertion.Kind.CONSTRUCTOR
            && (((JCMethodDecl) node).mods.flags & Flags.GENERATEDCONSTR) != 0) {
          Tree parent = path.getParentPath().getLeaf();
          pos = TreePathUtil.getEndPosition(parent, tree) - 1;
          insertRecord = null; // TODO
        } else {
          // looking for the declaration
          pos = dpf.scan(node, null);
          insertRecord = astRecord(node);
          assert pos != null;
          if (dbug.isEnabled()) {
            dbug.debug("pos=%d at declaration: %s%n", pos, node.getClass());
          }
        }
      }

      if (pos != null) {
        assert pos >= 0 : String.format("pos: %s%nnode: %s%ninsertion: %s%n", pos, node, i);
        astInsertions.put(insertRecord, i);
      }
      return pos;
    } catch (Throwable e) {
      reportInsertionError(i, e);
      return null;
    }
  }

  /**
   * Returns the position at which to insert an extends clause into a class that has none. If the
   * result is non-null, sets {@code i} to generate the extends clause.
   *
   * @param cd a class declaration that has no extends clause
   * @param i the insertion of an annotation on the extends clause
   * @return the position after the class's name and type parameters, or null if {@code cd} is
   *     anonymous, if {@code i} is not the insertion of an annotation, or if {@code cd} has no type
   *     parameters and is not declared by the keyword {@code class}
   */
  private @Nullable Integer implicitClassBoundPosition(JCClassDecl cd, Insertion i) {
    Integer pos;
    if (cd.sym == null || cd.sym.isAnonymous() || i.getKind() != Insertion.Kind.ANNOTATION) {
      return null;
    }
    JCModifiers mods = cd.getModifiers();
    String name = cd.getSimpleName().toString();
    if (cd.typarams == null || cd.typarams.isEmpty()) {
      // If the class has no modifiers, then their end position is Position.NOPOS, which is
      // negative.
      int start = Math.max(cd.getStartPosition(), TreePathUtil.getEndPosition(mods, tree));
      // Do not use `cd.toString()`, whose text can differ from the source code.  For example, it
      // contains `@A()` where the source code contains `@A`.
      CharSequence s;
      try {
        s = tree.getSourceFile().getCharContent(true);
      } catch (IOException e) {
        throw new RuntimeException(e);
      }
      Pattern p =
          Pattern.compile(
              "(?:\\s|"
                  + comment
                  + ")*+class(?:\\s|"
                  + comment
                  + ")++"
                  + Pattern.quote(name)
                  + "\\b",
              Pattern.MULTILINE);
      Matcher m = p.matcher(s).region(start, s.length());
      if (!m.lookingAt()) {
        return null;
      }
      pos = m.end();
    } else { // generic class
      JCTypeParameter param = cd.typarams.get(cd.typarams.length() - 1);
      int start = TreePathUtil.getEndPosition(param, tree);
      pos = getFirstInstanceAfter('>', start) + 1;
    }
    ((AnnotationInsertion) i).setGenerateExtends(true);
    return pos;
  }

  /**
   * Returns the start position of the method's name. In particular, works properly for
   * constructors, for which the name field in the AST is always {@code <init>} instead of the name
   * from the source.
   *
   * @param node AST node of method declaration
   * @return position of method name (from {@link JCMethodDecl#sym}) in source
   */
  private int findMethodName(JCMethodDecl node) {
    String sym = node.sym.toString();
    String name = sym.substring(0, sym.indexOf('('));
    JCModifiers mods = node.getModifiers();
    JCBlock body = node.body;
    if ((mods.flags & Flags.GENERATEDCONSTR) != 0) {
      return Position.NOPOS;
    }
    int nodeStart = node.getStartPosition();
    int nodeEnd = TreePathUtil.getEndPosition(node, tree);
    int nodeLength = nodeEnd - nodeStart;
    int modsLength =
        TreePathUtil.getEndPosition(mods, tree)
            - mods.getStartPosition(); // can't trust string length!
    int bodyLength =
        body == null ? 1 : TreePathUtil.getEndPosition(body, tree) - body.getStartPosition();
    int start = nodeStart + modsLength;
    int end = nodeStart + nodeLength - bodyLength;
    int angle = name.lastIndexOf('>'); // check for type params
    if (angle >= 0) {
      name = name.substring(angle + 1);
    }

    try {
      CharSequence s = tree.getSourceFile().getCharContent(true);
      String regex = "\\b" + Pattern.quote(name) + "\\b"; // sufficient?
      Pattern pat = Pattern.compile(regex, Pattern.MULTILINE);
      Matcher mat = pat.matcher(s).region(start, end);
      return mat.find() ? mat.start() : Position.NOPOS;
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }

  /**
   * Determines if the annotation in the given insertion is already present at the given location in
   * the AST. An annotation on an enclosing class or method is not at the given location. For
   * example, an annotation on a class is not on the class's extends clause.
   *
   * @param path the location in the AST to check for the annotation
   * @param ins the annotation to check for
   * @return {@code true} if the given annotation is already at the given location in the AST,
   *     {@code false} otherwise
   */
  private boolean alreadyPresent(TreePath path, Insertion ins) {
    List<? extends AnnotationTree> alreadyPresent = null;
    // The previously-visited node, which is a child of `n`; null if `n` is the leaf of `path`.
    Tree child = null;
    if (path != null) {
      for (Tree n : path) {
        if (n instanceof ClassTree ct) {
          // If `child` is non-null, then `path` leads to a part of the class, such as its extends
          // clause, that the class's modifiers do not annotate.
          if (child == null) {
            alreadyPresent = ct.getModifiers().getAnnotations();
          }
          break;
        } else if (n instanceof MethodTree mt) {
          // A method's modifiers annotate the method and its return type, but not any other part of
          // the method, such as the bound of a type parameter.
          @SuppressWarnings("interning:not.interned") // reference equality check
          boolean isReturnType = child == mt.getReturnType();
          if (child == null || isReturnType) {
            alreadyPresent = mt.getModifiers().getAnnotations();
          }
          break;
        } else if (n instanceof TypeParameterTree tpt) {
          // An insertion on the implicit bound of a type parameter also matches the type parameter,
          // but the type parameter's annotations are not on the bound.
          if (child == null && !ins.getCriteria().onBoundZero()) {
            alreadyPresent = tpt.getAnnotations();
          }
          break;
        } else if (n instanceof NewArrayTree nat) {
          if (child == null) {
            alreadyPresent = newArrayAnnotations(nat, ins.getCriteria());
          }
          break;
        } else if (n instanceof VariableTree vt) {
          @SuppressWarnings("interning:not.interned") // reference equality check
          boolean foundChild = child != null && vt.getInitializer() == child;
          if (foundChild) {
            break;
          }
          alreadyPresent = vt.getModifiers().getAnnotations();
          break;
        } else if (n instanceof TypeCastTree tct) {
          Tree type = tct.getType();
          if (type instanceof AnnotatedTypeTree att) {
            alreadyPresent = att.getAnnotations();
          }
          break;
        } else if (n instanceof InstanceOfTree iot) {
          Tree type = iot.getType();
          if (type instanceof AnnotatedTypeTree att) {
            alreadyPresent = att.getAnnotations();
          }
          break;
        } else if (n instanceof NewClassTree) {
          JCNewClass nc = (JCNewClass) n;
          if (nc.clazz instanceof AnnotatedTypeTree att) {
            alreadyPresent = att.getAnnotations();
          }
          break;
        } else if (n instanceof ParameterizedTypeTree) {
          // If we pass through a parameterized type, stop, otherwise we
          // mix up annotations on the outer type.
          break;
        } else if (n instanceof ArrayTypeTree att2) {
          Tree type = att2.getType();
          if (type instanceof AnnotatedTypeTree att) {
            alreadyPresent = att.getAnnotations();
          }
          break;
        } else if (n instanceof AnnotatedTypeTree att) {
          alreadyPresent = att.getAnnotations();
          break;
        }

        child = n;
        // TODO: don't add cast insertion if it's already present.
      }
    }

    if (Main.temporaryDebug) {
      Tree leaf = path.getLeaf();
      System.out.printf(
          "alreadyPresent(%s, %s)%n  leaf (%s) = %s%n  => %s%n",
          path, ins, leaf.getKind(), leaf, alreadyPresent);
    }

    if (alreadyPresent != null) {
      for (AnnotationTree at : alreadyPresent) {
        // Compare the to-be-inserted annotation to the existing
        // annotation, ignoring its arguments (duplicate annotations are
        // never allowed even if they differ in arguments).  If we did
        // have to compare our arguments, we'd have to deal with enum
        // arguments potentially being fully qualified or not:
        // @Retention(java.lang.annotation.RetentionPolicy.CLASS) vs
        // @Retention(RetentionPolicy.CLASS)
        String ann = at.getAnnotationType().toString();
        // strip off leading @ along w/any leading or trailing whitespace
        String text = ins.getText();
        String iann =
            Main.removeArgs(text).annotationClass().trim().substring(text.startsWith("@") ? 1 : 0);
        String iannNoPackage = Insertion.removePackage(iann).annotation();
        // System.out.printf("Comparing: %s %s %s%n", ann, iann, iannNoPackage);
        if (ann.equals(iann) || ann.equals(iannNoPackage) || resolvesTo(at, iann)) {
          dbug.debug("Already present, not reinserting: %s%n", ann);
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns the annotations that are written on one part of an array creation expression: on one of
   * its dimensions or on its element type.
   *
   * @param newArray an array creation expression
   * @param criteria the criteria of an insertion that matches {@code newArray}; they select the
   *     part of {@code newArray}
   * @return the annotations on the part of {@code newArray} that {@code criteria} selects; empty if
   *     that part has no annotations or is not written in the source code
   */
  private static List<? extends AnnotationTree> newArrayAnnotations(
      NewArrayTree newArray, Criteria criteria) {
    // The number of dimensions that precede the selected part.  For example, in
    // `new @A String @B [2] @C [3]`, the depths of @B, @C, and @A are 0, 1, and 2.
    int depth = 0;
    GenericArrayLocationCriterion galc = criteria.getGenericArrayLocation();
    if (galc != null) {
      depth += galc.getLocation().size();
    }
    ASTPath astPath = criteria.getASTPath();
    if (astPath != null) {
      ASTPath.ASTEntry entry = astPath.getLast();
      if (entry.getTreeKind() != Tree.Kind.NEW_ARRAY || !entry.childSelectorIs(ASTPath.TYPE)) {
        return List.of();
      }
      depth += entry.getArgument();
    }

    // `newArray` itself represents each dimension that has a size, or only the first dimension if
    // no dimension has a size.  Its type represents the other dimensions.
    int numSizes = newArray.getDimensions().size();
    if (depth < numSizes) {
      return newArray.getDimAnnotations().get(depth);
    }
    if (numSizes == 0 && depth == 0) {
      return newArray.getAnnotations();
    }
    Tree type = newArray.getType();
    for (int i = Math.max(numSizes, 1); i < depth; i++) {
      if (type instanceof AnnotatedTypeTree att) {
        type = att.getUnderlyingType();
      }
      if (!(type instanceof ArrayTypeTree arrayType)) {
        return List.of();
      }
      type = arrayType.getType();
    }
    if (type instanceof ParameterizedTypeTree ptt) {
      // In `new @A List<?>[2]`, the annotation is on `List`.
      type = ptt.getType();
    }
    return type instanceof AnnotatedTypeTree att ? att.getAnnotations() : List.of();
  }

  /**
   * Returns true if the given annotation, which might be written as a simple name, is a use of the
   * annotation interface with the given fully-qualified name. Returns false if the compiler could
   * not resolve the annotation, such as when its annotation interface is not on the classpath.
   *
   * @param at an annotation in the source code
   * @param annotationName the binary name or canonical name of an annotation interface; that is, a
   *     member annotation interface may be separated from its containing class by either "$" or "."
   * @return true if {@code at} is a use of the annotation interface named {@code annotationName}
   */
  private static boolean resolvesTo(AnnotationTree at, String annotationName) {
    Symbol sym = TreeInfo.symbol((JCTree) at.getAnnotationType());
    // Do not convert "$" to ".", because "$" is a legal character in an identifier.
    return sym != null
        && (sym.flatName().contentEquals(annotationName)
            || sym.getQualifiedName().contentEquals(annotationName));
  }

  /**
   * Reports an error inserting an insertion to {@code System.err}.
   *
   * @param i the insertion that caused the error
   * @param e the error. If there's a message, it will be printed.
   */
  public static void reportInsertionError(Insertion i, Throwable e) {
    System.err.println("Error processing insertion:");
    System.err.println("\t" + i);
    if (e.getMessage() != null) {
      // If the message has multiple lines, indent them so it's easier to read.
      System.err.println(
          "\tError: "
              + e.getMessage().replace(System.lineSeparator(), System.lineSeparator() + "\t\t"));
    }
    if (dbug.isEnabled() || Main.print_error_stack) {
      e.printStackTrace();
    } else {
      System.err.println("\tRun with --print_error_stack to see the stack trace.");
    }
    System.err.println("\tThis insertion will be skipped.");
  }

  /**
   * Modifies the given receiver insertion so that it contains the type information necessary to
   * insert a full method declaration receiver parameter. This is for receiver insertions where a
   * receiver does not already exist in the source code. This will also add the annotations to be
   * inserted to the correct part of the receiver type.
   *
   * @param path the location in the AST to insert the receiver
   * @param receiver details of the receiver to insert
   * @param method the method the receiver is being inserted into
   */
  private void addReceiverType(TreePath path, ReceiverInsertion receiver, MethodTree method) {
    // Find the name of the class with type parameters to create the receiver. Walk up the tree and
    // pick up class names to add to the receiver type. Since we're starting from the innermost
    // class, the classes we get to at earlier iterations of the loop are inside of the classes we
    // get to at later iterations.
    TreePath parent = path;
    Tree leaf = parent.getLeaf();
    Tree.Kind kind = leaf.getKind();
    // This is the outermost type, currently containing only the
    // annotation to add to the receiver.
    Type outerType = receiver.getType();
    DeclaredType baseType = receiver.getBaseType();
    // This holds the inner types as they're being read in.
    DeclaredType innerTypes = null;
    DeclaredType staticType = null;
    // For an inner class constructor, the receiver comes from the
    // superclass, so skip past the first type definition.
    // In JDK 11, the constructor's return type is null; in JDK 17, the return type is void.
    boolean isCon = ((MethodTree) leaf).getName().contentEquals("<init>");

    boolean skip = isCon;

    while (kind != Tree.Kind.COMPILATION_UNIT && kind != Tree.Kind.NEW_CLASS) {
      if (kind == Tree.Kind.CLASS
          || kind == Tree.Kind.INTERFACE
          || kind == Tree.Kind.ENUM
          || kind == Tree.Kind.ANNOTATION_TYPE) {
        ClassTree clazz = (ClassTree) leaf;
        String className = clazz.getSimpleName().toString();
        boolean isStatic =
            kind == Tree.Kind.INTERFACE
                || kind == Tree.Kind.ENUM
                || clazz.getModifiers().getFlags().contains(Modifier.STATIC);
        skip &= !isStatic;
        if (skip) {
          skip = false;
          receiver.setQualifyType(true);
        } else if (!className.isEmpty()) {
          // className will be empty for the CLASS node directly inside an
          // anonymous inner class NEW_CLASS node.
          DeclaredType inner = new DeclaredType(className);
          if (staticType == null) {
            // Only include type parameters on the classes to the right of and
            // including the rightmost static class.
            for (TypeParameterTree tree : clazz.getTypeParameters()) {
              inner.addTypeParameter(new DeclaredType(tree.getName().toString()));
            }
          }
          if (staticType == null && isStatic) {
            // If this is the first static class then move the annotations here.
            inner.setAnnotations(outerType.getAnnotations());
            outerType.clearAnnotations();
            staticType = inner;
          }
          if (innerTypes == null) {
            // This is the first type we've read in, so set it as the
            // innermost type.
            innerTypes = inner;
          } else {
            // inner (the type just read in this iteration) is outside of
            // innerTypes (the types already read in previous iterations).
            inner.setInnerType(innerTypes);
            innerTypes = inner;
          }
        }
      }
      parent = parent.getParentPath();
      leaf = parent.getLeaf();
      kind = leaf.getKind();
    }
    if (isCon && innerTypes == null) {
      throw new IllegalArgumentException(
          "can't annotate (non-existent) receiver of non-inner constructor");
    }

    // Merge innerTypes into outerType: outerType only has the annotations
    // on the receiver, while innerTypes has everything else. innerTypes can
    // have the annotations if it is a static class.
    baseType.setName(innerTypes.getName());
    baseType.setTypeParameters(innerTypes.getTypeParameters());
    baseType.setInnerType(innerTypes.getInnerType());
    if (staticType != null && !innerTypes.getAnnotations().isEmpty()) {
      outerType.setAnnotations(innerTypes.getAnnotations());
    }

    Type type = (staticType == null) ? baseType : staticType;
    Insertion.decorateType(
        receiver.getInnerTypeInsertions(), type, receiver.getCriteria().getASTPath());

    // If the method doesn't have parameters, don't add a comma.
    receiver.setAddComma(!method.getParameters().isEmpty());
  }

  private void addNewType(NewInsertion neu, NewArrayTree newArray) {
    DeclaredType baseType = neu.getBaseType();
    if (baseType.getName().isEmpty()) {
      List<String> annotations = neu.getType().getAnnotations();
      Type newType = Insertions.TypeTree.javacTypeToType(((JCTree.JCNewArray) newArray).type);
      for (String ann : annotations) {
        newType.addAnnotation(ann);
      }
      neu.setType(newType);
    }
    Insertion.decorateType(
        neu.getInnerTypeInsertions(), neu.getType(), neu.getCriteria().getASTPath());
  }

  @SuppressWarnings("interning:not.interned")
  private void addConstructor(TreePath path, ConstructorInsertion cons, MethodTree method) {
    ReceiverInsertion recv = cons.getReceiverInsertion();
    assert method == (MethodTree) path.getLeaf();
    ClassTree parent = (ClassTree) path.getParentPath().getLeaf();
    DeclaredType baseType = cons.getBaseType();
    if (baseType.getName().isEmpty()) {
      List<String> annotations = baseType.getAnnotations();
      String className = parent.getSimpleName().toString();
      Type newType = new DeclaredType(className);
      cons.setType(newType);
      for (String ann : annotations) {
        newType.addAnnotation(ann);
      }
    }
    if (recv != null) {
      Iterator<Insertion> iter = cons.getInnerTypeInsertions().iterator();
      List<Insertion> recvInner = new ArrayList<>();
      addReceiverType(path, recv, method);
      while (iter.hasNext()) {
        Insertion i = iter.next();
        if (i.getCriteria().isOnReceiver()) {
          recvInner.add(i);
          iter.remove();
        }
      }
      Insertion.decorateType(recvInner, recv.getType(), cons.getCriteria().getASTPath());
    }
    Insertion.decorateType(
        cons.getInnerTypeInsertions(), cons.getType(), cons.getCriteria().getASTPath());
  }

  public SetMultimap<ASTRecord, Insertion> getPaths() {
    return Multimaps.unmodifiableSetMultimap(astInsertions);
  }

  /**
   * Scans the given tree with the given insertion list and returns the mapping from source position
   * to insertion text. The positions are sorted in decreasing order of index, so that inserting one
   * doesn't throw off the index for a subsequent one.
   *
   * <p><i>N.B.:</i> This method calls {@code scan()} internally.
   *
   * @param node the tree to scan
   * @param p the list of insertion criteria
   * @return the source position to insertion text mapping
   */
  public SetMultimap<PositionAndASTPath, Insertion> getInsertionsByPosition(
      JCCompilationUnit node, List<Insertion> p) {
    List<Insertion> uninserted = new ArrayList<>(p);
    this.scan(node, uninserted);
    // There may be many extra annotations in a .jaif file.  For instance,
    // the .jaif file may be for an entire library, but its compilation
    // units are processed one by one.
    // However, we should warn about any insertions that were within the
    // given compilation unit but still didn't get inserted.
    List<? extends Tree> typeDecls = node.getTypeDecls();
    for (Insertion i : uninserted) {
      InClassCriterion c = i.getCriteria().getInClass();
      if (c == null) {
        continue;
      }
      for (Tree t : typeDecls) {
        if (c.isSatisfiedBy(TreePath.getPath(node, t))) {
          // Avoid warnings about synthetic generated methods.
          // This test is too coarse, but is good enough for now.
          // There are also synthetic local variables; maybe suppress
          // warnings about them, too.
          if (!(i.getCriteria().isOnMethod("<init>()V") || i.getCriteria().isOnLocalVariable())) {
            // Should be made more user-friendly
            System.err.printf(
                "Found class %s, but unable to insert %s:%n  %s%n", c.className, i.getText(), i);
          }
        }
      }
    }
    if (dbug.isEnabled()) {
      // Output every insertion that was not given a position:
      for (Insertion i : uninserted) {
        System.err.println("Unable to insert: " + i);
      }
    }
    if (dbug.isEnabled()) {
      dbug.debug("getPositions => %d positions%n", insertions.size());
    }
    return Multimaps.unmodifiableSetMultimap(insertions);
  }

  /**
   * Scans the given tree with the given {@link Insertions} and returns the mapping from source
   * position to insertion text.
   *
   * <p><i>N.B.:</i> This method calls {@code scan()} internally.
   *
   * @param node the tree to scan
   * @param insertions the insertion criteria
   * @return the source position to insertion text mapping
   */
  public SetMultimap<PositionAndASTPath, Insertion> getPositions(
      JCCompilationUnit node, Insertions insertions) {
    List<Insertion> list = new ArrayList<>();
    treePathCache.clear();
    if (Main.temporaryDebug) {
      System.out.println("insertions size: " + insertions.size());
      System.out.println(
          "insertions.forOuterClass(\"\") size: " + insertions.forOuterClass(node, "").size());
      System.out.println("list pre-size: " + list.size());
    }
    list.addAll(insertions.forOuterClass(node, ""));
    if (Main.temporaryDebug) {
      System.out.println("list post-size: " + list.size());
    }
    for (JCTree decl : node.getTypeDecls()) {
      if (decl.getTag() == JCTree.Tag.CLASSDEF) {
        String name = ((JCClassDecl) decl).sym.className();
        Collection<Insertion> forClass = insertions.forOuterClass(node, name);
        if (Main.temporaryDebug) {
          System.out.println("insertions size: " + insertions.size());
          System.out.println("insertions.forOuterClass(" + name + ") size: " + forClass.size());
          System.out.println("list pre-size: " + list.size());
        }
        list.addAll(forClass);
        if (Main.temporaryDebug) {
          System.out.println("list post-size: " + list.size());
        }
      }
    }
    return getInsertionsByPosition(node, list);
  }

  //
  // TreePath Formatting, for debugging
  //

  /**
   * Returns a printed representation of a TreePath.
   *
   * @param path a TreePath
   * @return a printed representation of the given TreePath
   */
  public static String toString(TreePath path) {
    StringJoiner result = new StringJoiner(System.lineSeparator() + "    ");
    result.add("TreePath:");
    for (Tree t : path) {
      result.add(toStringTruncated(t, 65) + " " + t.getKind());
    }
    return result.toString();
  }

  /**
   * Returns a string representation of the leaf of the given path, using {@link
   * #toStringTruncated}.
   *
   * @param path a path
   * @param length the maximum length for the result; must be at least 6
   * @return a one-line string representation of the leaf of the given path that is no longer than
   *     {@code length} characters long
   */
  public static String leafToStringTruncated(TreePath path, int length) {
    if (path == null) {
      return "null";
    }
    return toStringTruncated(path.getLeaf(), length);
  }

  /**
   * Returns toString(), but without line separators.
   *
   * @param tree a tree
   * @return a one-line string representation of the tree
   */
  public static String toStringOneLine(Tree tree) {
    return tree.toString().trim().replaceAll("\\s+", " ");
  }

  /**
   * Returns either {@link #toStringOneLine} if it is no more than {@code length} characters, or
   * {@link #toStringOneLine} quoted and truncated.
   *
   * @param tree a tree
   * @param length the maximum length for the result; must be at least 6
   * @return a one-line string representation of the tree that is no longer than {@code length}
   *     characters long
   */
  public static String toStringTruncated(Tree tree, int length) {
    if (length < 6) {
      throw new IllegalArgumentException("bad length " + length);
    }
    String result = toStringOneLine(tree);
    if (result.length() > length) {
      // The quoting increases the likelihood that all delimiters are balanced in the result.
      // That makes it easier to manipulate the result (such as skipping over it) in an
      // editor.  The quoting also makes clear that the value is truncated.
      result = "\"" + result.substring(0, length - 5) + "...\"";
    }
    return result;
  }
}
