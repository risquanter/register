package com.risquanter.register.common

import zio.test.*
import vql.error.LiteralKind

import com.risquanter.register.common.FolSymbols.{QuerySort, Signatures}

/** How each sort's literal is written, and the catalog's constants keyed by
  * each valuation basis. */
object FolSymbolsSpec extends ZIOSpecDefault:

  override def spec: Spec[TestEnvironment & zio.Scope, Any] =
    suite("FolSymbols")(
      suite("QuerySort.literalKind")(
        test("a reference sort's literal is text, a figure's is a numeral, and a node or a mitigation takes no literal") {
          assertTrue(
            QuerySort.NodeNameLiteral.literalKind == Some(LiteralKind.Text),
            QuerySort.NodeIdLiteral.literalKind == Some(LiteralKind.Text),
            QuerySort.MitigationNameLiteral.literalKind == Some(LiteralKind.Text),
            QuerySort.MitigationIdLiteral.literalKind == Some(LiteralKind.Text),
            QuerySort.Loss.literalKind == Some(LiteralKind.Numeral),
            QuerySort.Probability.literalKind == Some(LiteralKind.Numeral),
            QuerySort.Node.literalKind == None,
            QuerySort.Mitigation.literalKind == None
          )
        }
      ),
      suite("Signatures.constants")(
        test("holds one constant per valuation basis, keyed by its literal, on the Mitigation sort") {
          assertTrue(
            ValuationBasis.values.forall(b => Signatures.constants.get(b.literal) == Some(QuerySort.Mitigation.typeId)),
            Signatures.constants.size == ValuationBasis.values.length
          )
        }
      )
    )

end FolSymbolsSpec
