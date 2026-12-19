package org.checkerframework.javacutil.trees;

import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.VariableTree;
import com.sun.tools.javac.code.BoundKind;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Symtab;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.TypeTag;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import com.sun.tools.javac.tree.JCTree;
import com.sun.tools.javac.tree.JCTree.JCExpression;
import com.sun.tools.javac.tree.TreeInfo;
import com.sun.tools.javac.tree.TreeMaker;
import com.sun.tools.javac.util.Context;
import com.sun.tools.javac.util.Names;
import java.util.List;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/**
 * The TreeBuilder permits the creation of new AST Trees using the non-public Java compiler API
 * TreeMaker.
 */
public class TreeBuilder {

  /** The javac {@link Elements} object. */
  protected final Elements elements;

  /** The javac {@link javax.lang.model.util.Types} object. */
  protected final Types modelTypes;

  /** The internal javac {@link com.sun.tools.javac.code.Types} object. */
  protected final com.sun.tools.javac.code.Types javacTypes;

  /** For constructing trees. */
  protected final TreeMaker maker;

  /** The javac {@link Names} object. */
  protected final Names names;

  /** The javac {@link Symtab} object. */
  protected final Symtab symtab;

  /** The javac {@link ProcessingEnvironment}. */
  protected final ProcessingEnvironment env;

  /**
   * Creates a new TreeBuilder.
   *
   * @param env the javac {@link ProcessingEnvironment}
   */
  public TreeBuilder(ProcessingEnvironment env) {
    this.env = env;
    Context context = ((JavacProcessingEnvironment) env).getContext();
    elements = env.getElementUtils();
    modelTypes = env.getTypeUtils();
    javacTypes = com.sun.tools.javac.code.Types.instance(context);
    maker = TreeMaker.instance(context);
    names = Names.instance(context);
    symtab = Symtab.instance(context);
  }

  /**
   * Builds an AST Tree to access the iterator() method of some iterable expression.
   *
   * @param iterableExpr an expression whose type is a subtype of Iterable
   * @return a MemberSelectTree that accesses the iterator() method of the expression
   */
  public MemberSelectTree buildIteratorMethodAccess(ExpressionTree iterableExpr) {
    // For a multi-catch parameter, whose type is a union type, this is the least upper bound of the
    // alternatives.  The synthetic call's receiver is still the original expression.
    TypeMirror exprUpperBound =
        TypesUtils.upperBoundForMemberLookup(TreeUtils.typeOf(iterableExpr));
    DeclaredType exprType = (DeclaredType) exprUpperBound;
    assert exprType != null : "expression must be of declared type Iterable<>";

    // Find the iterator() method that a call on the iterable expression invokes.  If the type
    // inherits iterator() from several supertypes, javac's method resolution chooses among them.
    Symbol.MethodSymbol iteratorMethod =
        (Symbol.MethodSymbol) ElementUtils.resolveNoArgumentCall(exprType, "iterator", env);
    if (iteratorMethod == null) {
      throw new BugInCF("no iterator method for %s of type %s", iterableExpr, exprType);
    }

    // The type of a generic method is a Type.ForAll; asMethodType() unwraps it.
    Type.MethodType methodType = iteratorMethod.asType().asMethodType();
    Symbol.TypeSymbol methodClass = methodType.asElement();
    // The return type of iterator() as a member of the iterable type, such as Iterator<T> for
    // List<T>.  It need not be a declared type:  it might be a type variable, as in
    // `class C<I extends Iterator<String>> implements Iterable<String> { I iterator(); }`.
    // asSuper() handles a type variable by using its upper bound.  As in javac's translation (JLS
    // 14.14.2), the result has type Iterator, even if iterator() returns a subtype, so the loop's
    // hasNext() and next() calls are Iterator's methods.
    // substituteMethodReturnType() captures exprType, so that a wildcard type argument becomes a
    // captured type variable, which asSuper() can handle.  javac captures the type of the iterable
    // expression, but not the declared bound of a type variable, which TypesUtils.upperBound()
    // returns, as for `T extends StringIterable<?>`.
    Type iteratorReturnType =
        (Type) TypesUtils.substituteMethodReturnType(iteratorMethod, exprType, env);
    Type iteratorSuper = javacTypes.asSuper(iteratorReturnType, symtab.iteratorType.asElement());
    if (iteratorSuper == null) {
      // For a raw receiver, the return type is erased (JLS 4.8), and the erasure might not be an
      // Iterator.  For example, the erasure of `I` in
      // `interface R<I extends Base & Iterator<String>> extends Iterable<String> { I iterator(); }`
      // is `Base`.  As in javac's translation, the iterator then has the raw type Iterator, and the
      // code below derives its type argument, if any, from the Iterable supertype of exprType.
      if (!TypesUtils.isRawCall(exprType, iteratorMethod, env)) {
        throw new BugInCF(
            "return type %s of %s is not an Iterator", iteratorReturnType, iteratorMethod);
      }
      iteratorSuper = javacTypes.erasure(symtab.iteratorType);
    }
    DeclaredType iteratorType = (DeclaredType) iteratorSuper;
    // True if the element type of `iteratorType` is a captured type variable that the code below
    // must not replace by its wildcard.
    boolean keepCapturedElementType = false;
    if (iteratorType.getTypeArguments().isEmpty()) {
      // iterator() might return a raw Iterator, even if the iterable expression's type is a
      // subtype of Iterable<X>, because an overriding method can return a raw type.  JLS 14.14.2
      // says that the iterator has type Iterator<X> in that case, too.
      // As javac does, capture exprType before projecting it to Iterable.  exprType might be the
      // uncaptured bound of a type variable, such as C<?> for `T extends C<?>`, and projecting
      // C<?> would yield Iterable<?>, which loses the bound of C's type parameter, such as
      // Integer for `class C<E extends Integer> implements Iterable<E>`.
      Type iterableSuper =
          javacTypes.asSuper(javacTypes.capture((Type) exprType), symtab.iterableType.tsym);
      if (iterableSuper != null && !iterableSuper.getTypeArguments().isEmpty()) {
        TypeMirror elementType = iterableSuper.getTypeArguments().get(0);
        if (elementType instanceof Type.CapturedType capturedElementType) {
          // The code below would replace the captured type variable by its wildcard, which might
          // not record the bound of the type parameter.  Use a wildcard whose upper bound is the
          // captured type variable's, which incorporates that bound, such as `? extends Integer`.
          // getWildcardType() rejects some kinds of bounds, such as an intersection type; in that
          // case, keep the captured type variable, whose upper bound is that intersection type.
          // For example, for `class D<E extends Integer & Serializable> implements Iterable<E>`
          // and an expression of type `D<? extends Number>`, the bound is `Integer & Serializable`,
          // but the wildcard is `? extends Number`, so replacing the captured type variable by its
          // wildcard would lose the bound Integer that unboxing the element needs.
          TypeMirror captureUpperBound = capturedElementType.getUpperBound();
          TypeKind boundKind = captureUpperBound.getKind();
          if (boundKind == TypeKind.DECLARED
              || boundKind == TypeKind.ARRAY
              || boundKind == TypeKind.TYPEVAR) {
            elementType = modelTypes.getWildcardType(captureUpperBound, null);
          } else {
            keepCapturedElementType = true;
          }
        }
        iteratorType =
            modelTypes.getDeclaredType((TypeElement) symtab.iteratorType.tsym, elementType);
      }
    }

    int numIterTypeArgs = iteratorType.getTypeArguments().size();
    assert numIterTypeArgs <= 1 : "expected at most one type argument for Iterator";

    if (numIterTypeArgs == 1 && !keepCapturedElementType) {
      TypeMirror elementType = iteratorType.getTypeArguments().get(0);
      // Remove captured type variable from a wildcard.
      if (elementType instanceof Type.CapturedType captured) {
        elementType = captured.wildcard;
        // The wildcard might lack a bound of the capture that unboxing conversion depends on.  The
        // upper bound of the captured type variable is the greatest lower bound of the wildcard's
        // bound and the bound of the type parameter (JLS 5.1.10), so it might be more specific
        // than the wildcard's bound.  For example, given `class C<E extends Integer> implements
        // Iterable<E>`, the element of a `C<?>` or a `C<? extends Number>` is an Integer.
        // buildNextMethodAccess gives next() the wildcard's upper bound, and a loop variable of
        // primitive type unboxes the element only if that bound is a boxed primitive type.
        TypeMirror boxed = TypesUtils.boxedPrimitiveForUnboxing(captured, modelTypes);
        if (boxed != null && !TypesUtils.isUnboxable(elementType, modelTypes)) {
          elementType = new Type.WildcardType((Type) boxed, BoundKind.EXTENDS, symtab.boundClass);
        }
        TypeElement iteratorElt = (TypeElement) modelTypes.asElement(iteratorType);
        assert iteratorElt != null
            : "@AssumeAssertion(nullness): the iterator type always has an element";

        iteratorType = modelTypes.getDeclaredType(iteratorElt, elementType);
      }
    }

    // Replace the iterator method's generic return type with
    // the actual element type of the expression.
    Type.MethodType updatedMethodType =
        new Type.MethodType(
            com.sun.tools.javac.util.List.nil(),
            (Type) iteratorType,
            com.sun.tools.javac.util.List.nil(),
            methodClass);

    JCTree.JCFieldAccess iteratorAccess = TreeUtils.Select(maker, iterableExpr, iteratorMethod);
    iteratorAccess.setType(updatedMethodType);

    return iteratorAccess;
  }

  /**
   * Builds a {@link MemberSelectTree} for accessing the {@code close} method of an expression that
   * implements {@link AutoCloseable}. This method is used when desugaring try-with-resources
   * statements during CFG construction.
   *
   * @param autoCloseableExpr the expression
   * @return the member select tree
   */
  public MemberSelectTree buildCloseMethodAccess(ExpressionTree autoCloseableExpr) {
    TypeMirror exprType = TreeUtils.typeOf(autoCloseableExpr);
    ExecutableElement closeMethod = ElementUtils.resolveNoArgumentCall(exprType, "close", env);
    if (closeMethod == null) {
      throw new BugInCF("no close method for %s of type %s", autoCloseableExpr, exprType);
    }
    return TreeUtils.Select(maker, autoCloseableExpr, (Symbol) closeMethod);
  }

  /**
   * Builds an AST Tree to access the hasNext() method of an iterator.
   *
   * @param iteratorExpr an expression whose type is a subtype of Iterator
   * @return a MemberSelectTree that accesses the hasNext() method of the expression
   */
  public MemberSelectTree buildHasNextMethodAccess(ExpressionTree iteratorExpr) {
    DeclaredType exprType = (DeclaredType) TreeUtils.typeOf(iteratorExpr);
    assert exprType != null : "expression must be of declared type Iterator<>";

    Symbol.MethodSymbol hasNextMethod =
        (Symbol.MethodSymbol) ElementUtils.resolveNoArgumentCall(exprType, "hasNext", env);
    if (hasNextMethod == null) {
      throw new BugInCF("no hasNext method for %s of type %s", iteratorExpr, exprType);
    }

    JCTree.JCFieldAccess hasNextAccess = TreeUtils.Select(maker, iteratorExpr, hasNextMethod);
    hasNextAccess.setType(hasNextMethod.asType());

    return hasNextAccess;
  }

  /**
   * Builds an AST Tree to access the next() method of an iterator.
   *
   * @param iteratorExpr an expression whose type is a subtype of Iterator
   * @return a MemberSelectTree that accesses the next() method of the expression
   */
  public MemberSelectTree buildNextMethodAccess(ExpressionTree iteratorExpr) {
    DeclaredType exprType = (DeclaredType) TreeUtils.typeOf(iteratorExpr);
    assert exprType != null : "expression must be of declared type Iterator<>";

    Symbol.MethodSymbol nextMethod =
        (Symbol.MethodSymbol) ElementUtils.resolveNoArgumentCall(exprType, "next", env);
    if (nextMethod == null) {
      throw new BugInCF("no next method for %s of type %s", iteratorExpr, exprType);
    }

    // The type of a generic method is a Type.ForAll; asMethodType() unwraps it.
    Type.MethodType methodType = nextMethod.asType().asMethodType();
    Symbol.TypeSymbol methodClass = methodType.asElement();
    Type elementType;

    if (exprType.getTypeArguments().isEmpty()) {
      elementType = symtab.objectType;
    } else {
      elementType = (Type) exprType.getTypeArguments().get(0);
      // The type argument might be a wildcard, such as `? extends Integer`:
      // buildIteratorMethodAccess replaces a captured type variable by its wildcard.  The value
      // that next() returns has the wildcard's upper bound, such as Integer, which assignment
      // conversion to a primitive loop variable, such as `long`, unboxes and widens.
      if (elementType.hasTag(TypeTag.WILDCARD)) {
        elementType = javacTypes.wildUpperBound(elementType);
      }
    }

    // Replace the next method's generic return type with
    // the actual element type of the expression.
    Type.MethodType updatedMethodType =
        new Type.MethodType(
            com.sun.tools.javac.util.List.nil(),
            elementType,
            com.sun.tools.javac.util.List.nil(),
            methodClass);

    JCTree.JCFieldAccess nextAccess = TreeUtils.Select(maker, iteratorExpr, nextMethod);
    nextAccess.setType(updatedMethodType);

    return nextAccess;
  }

  /**
   * Builds an AST Tree to dereference the length field of an array.
   *
   * @param expression the array expression whose length is being accessed
   * @return a MemberSelectTree to dereference the length of the array
   */
  public MemberSelectTree buildArrayLengthAccess(ExpressionTree expression) {
    return TreeUtils.Select(maker, expression, symtab.lengthVar);
  }

  /**
   * Builds an AST Tree to call a method designated by the argument expression.
   *
   * @param methodExpr an expression denoting a method with no arguments
   * @return a MethodInvocationTree to call the argument method
   */
  public MethodInvocationTree buildMethodInvocation(ExpressionTree methodExpr) {
    return maker.App((JCTree.JCExpression) methodExpr);
  }

  /**
   * Builds an AST Tree to call a method designated by methodExpr, with one argument designated by
   * argExpr.
   *
   * @param methodExpr an expression denoting a method with one argument
   * @param argExpr an expression denoting an argument to the method
   * @return a MethodInvocationTree to call the argument method
   */
  public MethodInvocationTree buildMethodInvocation(
      ExpressionTree methodExpr, ExpressionTree argExpr) {
    return maker.App(
        (JCTree.JCExpression) methodExpr,
        com.sun.tools.javac.util.List.of((JCTree.JCExpression) argExpr));
  }

  /**
   * Builds an AST Tree to declare and initialize a variable, with no modifiers.
   *
   * @param type the type of the variable
   * @param name the name of the variable
   * @param owner the element containing the new symbol
   * @param initializer the initializer expression
   * @return a VariableDeclTree declaring the new variable
   */
  public VariableTree buildVariableDecl(
      TypeMirror type, String name, Element owner, ExpressionTree initializer) {
    DetachedVarSymbol sym =
        new DetachedVarSymbol(0, names.fromString(name), (Type) type, (Symbol) owner);
    VariableTree tree = maker.VarDef(sym, (JCTree.JCExpression) initializer);
    sym.setDeclaration(tree);
    return tree;
  }

  /**
   * Builds an AST Tree to declare and initialize a variable. The type of the variable is specified
   * by a Tree.
   *
   * @param type the type of the variable, as a Tree
   * @param name the name of the variable
   * @param owner the element containing the new symbol
   * @param initializer the initializer expression
   * @return a VariableDeclTree declaring the new variable
   */
  public VariableTree buildVariableDecl(
      Tree type, String name, Element owner, ExpressionTree initializer) {
    Type typeMirror = (Type) TreeUtils.typeOf(type);
    DetachedVarSymbol sym =
        new DetachedVarSymbol(0, names.fromString(name), typeMirror, (Symbol) owner);
    JCTree.JCModifiers mods = maker.Modifiers(0);
    JCTree.JCVariableDecl decl =
        maker.VarDef(mods, sym.name, (JCTree.JCExpression) type, (JCTree.JCExpression) initializer);
    decl.setType(typeMirror);
    decl.sym = sym;
    sym.setDeclaration(decl);
    return decl;
  }

  /**
   * Builds an AST Tree to refer to a variable.
   *
   * @param decl the declaration of the variable
   * @return an IdentifierTree to refer to the variable
   */
  public IdentifierTree buildVariableUse(VariableTree decl) {
    return (IdentifierTree) maker.Ident((JCTree.JCVariableDecl) decl);
  }

  /**
   * Builds an AST Tree to cast the type of an expression.
   *
   * @param type the type to cast to
   * @param expr the expression to be cast
   * @return a cast of the expression to the type
   */
  public TypeCastTree buildTypeCast(TypeMirror type, ExpressionTree expr) {
    return maker.TypeCast((Type) type, (JCTree.JCExpression) expr);
  }

  /**
   * Builds an AST Tree to assign an expression to a variable.
   *
   * @param variable the declaration of the variable to assign to
   * @param expr the expression to be assigned
   * @return a statement assigning the expression to the variable
   */
  public StatementTree buildAssignment(VariableTree variable, ExpressionTree expr) {
    return maker.Assignment(TreeInfo.symbolFor((JCTree) variable), (JCTree.JCExpression) expr);
  }

  /**
   * Builds an AST Tree to assign an RHS expression to an LHS expression.
   *
   * @param lhs the expression to be assigned to
   * @param rhs the expression to be assigned
   * @return a statement assigning the expression to the variable
   */
  public AssignmentTree buildAssignment(ExpressionTree lhs, ExpressionTree rhs) {
    JCTree.JCAssign assign = maker.Assign((JCTree.JCExpression) lhs, (JCTree.JCExpression) rhs);
    assign.setType((Type) TreeUtils.typeOf(lhs));
    return assign;
  }

  /** Builds an AST Tree representing a literal value of primitive or String type. */
  public LiteralTree buildLiteral(Object value) {
    return maker.Literal(value);
  }

  /**
   * Builds an AST Tree representing the null literal.
   *
   * @return a Tree representing {@code null}
   */
  public LiteralTree buildNullLiteral() {
    JCTree.JCLiteral literal = maker.Literal(TypeTag.BOT, null);
    literal.setType(symtab.botType);
    return literal;
  }

  /**
   * Builds an AST Tree to compare two operands with less than.
   *
   * @param left the left operand tree
   * @param right the right operand tree
   * @return a Tree representing "left &lt; right"
   */
  public BinaryTree buildLessThan(ExpressionTree left, ExpressionTree right) {
    JCTree.JCBinary binary =
        maker.Binary(JCTree.Tag.LT, (JCTree.JCExpression) left, (JCTree.JCExpression) right);
    binary.setType((Type) modelTypes.getPrimitiveType(TypeKind.BOOLEAN));
    return binary;
  }

  /**
   * Builds an AST Tree to dereference an array.
   *
   * @param array the array to dereference
   * @param index the index at which to dereference
   * @return a Tree representing the dereference
   */
  public ArrayAccessTree buildArrayAccess(ExpressionTree array, ExpressionTree index) {
    ArrayType arrayType = (ArrayType) TreeUtils.typeOf(array);
    JCTree.JCArrayAccess access =
        maker.Indexed((JCTree.JCExpression) array, (JCTree.JCExpression) index);
    access.setType((Type) arrayType.getComponentType());
    return access;
  }

  /**
   * Builds an AST Tree to refer to a class name.
   *
   * @param elt an element representing the class
   * @return an IdentifierTree referring to the class
   */
  public IdentifierTree buildClassUse(Element elt) {
    return maker.Ident((Symbol) elt);
  }

  /**
   * Builds an AST Tree to access the valueOf() method of a boxed type such as Short or Float.
   *
   * @param expr an expression whose type is a boxed type
   * @return a MemberSelectTree that accesses the valueOf() method of the expression
   */
  public MemberSelectTree buildValueOfMethodAccess(Tree expr) {
    TypeMirror boxedType = TreeUtils.typeOf(expr);

    assert TypesUtils.isBoxedPrimitive(boxedType);

    // Find the valueOf(unboxedType) method of the boxed type
    Symbol.MethodSymbol valueOfMethod = getValueOfMethod(env, boxedType);

    Type.MethodType methodType = (Type.MethodType) valueOfMethod.asType();

    JCTree.JCFieldAccess valueOfAccess = TreeUtils.Select(maker, expr, valueOfMethod);
    valueOfAccess.setType(methodType);

    return valueOfAccess;
  }

  /** Returns the valueOf method of a boxed type such as Short or Float. */
  public static Symbol.MethodSymbol getValueOfMethod(
      ProcessingEnvironment env, TypeMirror boxedType) {
    Symbol.MethodSymbol valueOfMethod = null;

    TypeMirror unboxedType = env.getTypeUtils().unboxedType(boxedType);
    TypeElement boxedElement = (TypeElement) ((DeclaredType) boxedType).asElement();
    for (ExecutableElement method :
        ElementFilter.methodsIn(env.getElementUtils().getAllMembers(boxedElement))) {
      if (method.getSimpleName().contentEquals("valueOf")) {
        List<? extends VariableElement> params = method.getParameters();
        if (params.size() == 1
            && env.getTypeUtils().isSameType(params.get(0).asType(), unboxedType)) {
          valueOfMethod = (Symbol.MethodSymbol) method;
        }
      }
    }

    assert valueOfMethod != null
        : "@AssumeAssertion(nullness): no valueOf method declared for boxed type";
    return valueOfMethod;
  }

  /**
   * Builds an AST Tree to access the *Value() method of a boxed type such as Short or Float, where
   * * is the corresponding primitive type (i.e. shortValue or floatValue).
   *
   * @param expr an expression to whose type unboxing conversion applies (see {@link
   *     TypesUtils#boxedPrimitiveForUnboxing})
   * @return a MemberSelectTree that accesses the *Value() method of the expression
   */
  public MemberSelectTree buildPrimValueMethodAccess(Tree expr) {
    TypeMirror exprType = TreeUtils.typeOf(expr);
    TypeMirror boxedType = TypesUtils.boxedPrimitiveForUnboxing(exprType, modelTypes);
    if (boxedType == null) {
      throw new BugInCF("Cannot unbox %s of type %s", expr, exprType);
    }
    TypeElement boxedElement = (TypeElement) ((DeclaredType) boxedType).asElement();

    TypeMirror unboxedType = modelTypes.unboxedType(boxedType);

    // Find the *Value() method of the boxed type
    String primValueName = unboxedType.toString() + "Value";
    Symbol.MethodSymbol primValueMethod = null;

    for (ExecutableElement method : ElementFilter.methodsIn(elements.getAllMembers(boxedElement))) {
      if (method.getSimpleName().contentEquals(primValueName) && method.getParameters().isEmpty()) {
        primValueMethod = (Symbol.MethodSymbol) method;
      }
    }

    assert primValueMethod != null
        : "@AssumeAssertion(nullness): no *Value method declared for boxed type";

    Type.MethodType methodType = (Type.MethodType) primValueMethod.asType();

    JCTree.JCFieldAccess primValueAccess = TreeUtils.Select(maker, expr, primValueMethod);
    primValueAccess.setType(methodType);

    return primValueAccess;
  }

  /**
   * Maps public AST Tree.Kinds to internal javac JCTree.Tags.
   *
   * @param kind a tree kind
   * @return the javac tag that corresponds to the tree kind
   */
  public JCTree.Tag kindToTag(Tree.Kind kind) {
    return switch (kind) {
      case AND -> JCTree.Tag.BITAND;
      case AND_ASSIGNMENT -> JCTree.Tag.BITAND_ASG;
      case ANNOTATION -> JCTree.Tag.ANNOTATION;
      case ANNOTATION_TYPE -> JCTree.Tag.TYPE_ANNOTATION;
      case ARRAY_ACCESS -> JCTree.Tag.INDEXED;
      case ARRAY_TYPE -> JCTree.Tag.TYPEARRAY;
      case ASSERT -> JCTree.Tag.ASSERT;
      case ASSIGNMENT -> JCTree.Tag.ASSIGN;
      case BITWISE_COMPLEMENT -> JCTree.Tag.COMPL;
      case BLOCK -> JCTree.Tag.BLOCK;
      case BREAK -> JCTree.Tag.BREAK;
      case CASE -> JCTree.Tag.CASE;
      case CATCH -> JCTree.Tag.CATCH;
      case CLASS -> JCTree.Tag.CLASSDEF;
      case CONDITIONAL_AND -> JCTree.Tag.AND;
      case CONDITIONAL_EXPRESSION -> JCTree.Tag.CONDEXPR;
      case CONDITIONAL_OR -> JCTree.Tag.OR;
      case CONTINUE -> JCTree.Tag.CONTINUE;
      case DIVIDE -> JCTree.Tag.DIV;
      case DIVIDE_ASSIGNMENT -> JCTree.Tag.DIV_ASG;
      case DO_WHILE_LOOP -> JCTree.Tag.DOLOOP;
      case ENHANCED_FOR_LOOP -> JCTree.Tag.FOREACHLOOP;
      case EQUAL_TO -> JCTree.Tag.EQ;
      case EXPRESSION_STATEMENT -> JCTree.Tag.EXEC;
      case FOR_LOOP -> JCTree.Tag.FORLOOP;
      case GREATER_THAN -> JCTree.Tag.GT;
      case GREATER_THAN_EQUAL -> JCTree.Tag.GE;
      case IDENTIFIER -> JCTree.Tag.IDENT;
      case IF -> JCTree.Tag.IF;
      case IMPORT -> JCTree.Tag.IMPORT;
      case INSTANCE_OF -> JCTree.Tag.TYPETEST;
      case LABELED_STATEMENT -> JCTree.Tag.LABELLED;
      case LEFT_SHIFT -> JCTree.Tag.SL;
      case LEFT_SHIFT_ASSIGNMENT -> JCTree.Tag.SL_ASG;
      case LESS_THAN -> JCTree.Tag.LT;
      case LESS_THAN_EQUAL -> JCTree.Tag.LE;
      case LOGICAL_COMPLEMENT -> JCTree.Tag.NOT;
      case MEMBER_SELECT -> JCTree.Tag.SELECT;
      case METHOD -> JCTree.Tag.METHODDEF;
      case METHOD_INVOCATION -> JCTree.Tag.APPLY;
      case MINUS -> JCTree.Tag.MINUS;
      case MINUS_ASSIGNMENT -> JCTree.Tag.MINUS_ASG;
      case MODIFIERS -> JCTree.Tag.MODIFIERS;
      case MULTIPLY -> JCTree.Tag.MUL;
      case MULTIPLY_ASSIGNMENT -> JCTree.Tag.MUL_ASG;
      case NEW_ARRAY -> JCTree.Tag.NEWARRAY;
      case NEW_CLASS -> JCTree.Tag.NEWCLASS;
      case NOT_EQUAL_TO -> JCTree.Tag.NE;
      case OR -> JCTree.Tag.BITOR;
      case OR_ASSIGNMENT -> JCTree.Tag.BITOR_ASG;
      case PARENTHESIZED -> JCTree.Tag.PARENS;
      case PLUS -> JCTree.Tag.PLUS;
      case PLUS_ASSIGNMENT -> JCTree.Tag.PLUS_ASG;
      case POSTFIX_DECREMENT -> JCTree.Tag.POSTDEC;
      case POSTFIX_INCREMENT -> JCTree.Tag.POSTINC;
      case PREFIX_DECREMENT -> JCTree.Tag.PREDEC;
      case PREFIX_INCREMENT -> JCTree.Tag.PREINC;
      case REMAINDER -> JCTree.Tag.MOD;
      case REMAINDER_ASSIGNMENT -> JCTree.Tag.MOD_ASG;
      case RETURN -> JCTree.Tag.RETURN;
      case RIGHT_SHIFT -> JCTree.Tag.SR;
      case RIGHT_SHIFT_ASSIGNMENT -> JCTree.Tag.SR_ASG;
      case SWITCH -> JCTree.Tag.SWITCH;
      case SYNCHRONIZED -> JCTree.Tag.SYNCHRONIZED;
      case THROW -> JCTree.Tag.THROW;
      case TRY -> JCTree.Tag.TRY;
      case TYPE_CAST -> JCTree.Tag.TYPECAST;
      case TYPE_PARAMETER -> JCTree.Tag.TYPEPARAMETER;
      case UNARY_MINUS -> JCTree.Tag.NEG;
      case UNARY_PLUS -> JCTree.Tag.POS;
      case UNION_TYPE -> JCTree.Tag.TYPEUNION;
      case UNSIGNED_RIGHT_SHIFT -> JCTree.Tag.USR;
      case UNSIGNED_RIGHT_SHIFT_ASSIGNMENT -> JCTree.Tag.USR_ASG;
      case VARIABLE -> JCTree.Tag.VARDEF;
      case WHILE_LOOP -> JCTree.Tag.WHILELOOP;
      case XOR -> JCTree.Tag.BITXOR;
      case XOR_ASSIGNMENT -> JCTree.Tag.BITXOR_ASG;
      default -> JCTree.Tag.NO_TAG;
    };
  }

  /**
   * Builds an AST Tree to perform a binary operation.
   *
   * @param type result type of the operation
   * @param op an AST Tree operator
   * @param left the left operand tree
   * @param right the right operand tree
   * @return a Tree representing "left op right"
   */
  public BinaryTree buildBinary(
      TypeMirror type, Tree.Kind op, ExpressionTree left, ExpressionTree right) {
    JCTree.Tag jcOp = kindToTag(op);
    JCTree.JCBinary binary =
        maker.Binary(jcOp, (JCTree.JCExpression) left, (JCTree.JCExpression) right);
    binary.setType((Type) type);
    return binary;
  }

  /**
   * Builds an AST Tree to create a new array with initializers.
   *
   * @param componentType component type of the new array
   * @param elems expression trees of initializers
   * @return a NewArrayTree to create a new array with initializers
   */
  public NewArrayTree buildNewArray(TypeMirror componentType, List<ExpressionTree> elems) {
    @SuppressWarnings("nullness:type.arguments.not.inferred") // Poly + inference bug.
    List<JCExpression> exprs = CollectionsP.mapList(JCExpression.class::cast, elems);

    JCTree.JCNewArray newArray =
        maker.NewArray(
            (JCTree.JCExpression) buildClassUse(((Type) componentType).tsym),
            com.sun.tools.javac.util.List.nil(),
            com.sun.tools.javac.util.List.from(exprs));
    newArray.setType(javacTypes.makeArrayType((Type) componentType));
    return newArray;
  }
}
