# ReScript highlighting comparison

The same [implementation](fixtures/Examples.res) and [interface](fixtures/Examples.resi) go through four ReScript grammars. ReScript 12.3.1 must format both files without changes. This checks syntax and formatting only. The examples do not need to type-check or run.

## Reproduce

Run in this directory with Node.js 22 or newer and Python 3.10 or newer in an active virtual environment. The script imports the lexer from `../src`. The npm packages are local to this comparison.

```sh
python3 -m pip install Pygments==2.21.0
npm ci --ignore-scripts
npm run compare
npm run check
```

`compare` prints the table. `check` verifies it against this file. Both commands require exact source reconstruction and fail on Pygments error tokens. Set `PYTHON` or `RESCRIPT` to select a different executable.

## Results

Pygments 2.21.0, PrismJS 1.30.0, Shiki 4.8.2 and highlightjs-rescript 0.2.2 on highlight.js 11.13.0 all preserved both input files.

The nested comment stays open through `still_comment` in Pygments and Shiki. PrismJS and highlightjs-rescript stop at the inner closing delimiter. In this sample, only Pygments keeps the escaped identifier `\"switch"` in a name scope and the full hex float `0x1.fp2` in a numeric scope. Pygments splits the interface parameter `~active` into an operator and a name.

Each cell shows the innermost labels on the first occurrence of the indicated text. The last four rows use the interface. Adjacent identical labels are collapsed. A plus sign separates labels, and `plain` means no specific scope. Label names vary by grammar, so different names alone do not indicate an error.

| Source span | Pygments | PrismJS | Shiki | highlightjs-rescript |
| --- | --- | --- | --- | --- |
| Nested comment tail · `still_comment` | `Comment.Multiline` | `plain` | `comment.block` | `plain` |
| After comment · `afterComment` | `Name` | `plain` | `variable` | `plain` |
| Escaped identifier · `\"switch"` | `Name` | `plain` + `string` | `plain` + `string.quoted.double` | `plain` + `string` |
| Character · `'A'` | `Literal.String.Char` | `char` | `string.quoted.single` | `string` |
| Comment inside string · `not_comment` | `Literal.String.Double` | `string` | `string.quoted.double` | `string` |
| Named variant · `#green` | `Name.Constant` | `class-name` | `variable.other.enummember` | `symbol` |
| Numeric variant · `#404` | `Name.Constant` | `class-name` + `number` | `variable.other.enummember` + `constant.numeric` | `plain` + `number` |
| Binary · `0b1011` | `Literal.Number.Bin` | `number` + `plain` | `constant.numeric` | `number` |
| Digit separator · `1_000` | `Literal.Number.Integer` | `number` + `plain` | `constant.numeric` | `number` |
| Hexadecimal float · `0x1.fp2` | `Literal.Number.Float` | `number` + `function` | `constant.numeric` + `punctuation.accessor` + `variable` | `number` + `plain` |
| Attribute · `@module` | `Name.Decorator` | `class-name` | `punctuation.decorator` + `entity.name.function` | `attribute` |
| Template text · `Welcome` | `Literal.String.Backtick` | `string` | `string.template` | `string` |
| Interpolation · `if` | `Keyword` | `keyword` | `meta.template.expression` | `keyword` |
| JSX element · `section` | `Name.Tag` | `tag` | `variable` | `tag` |
| JSX component · `Badge` | `Name.Tag` | `class-name` | `entity.name.class` | `title.class` |
| Async function · `async` | `Keyword` | `plain` | `keyword.control` | `keyword` |
| Pipe · `->` | `Operator` | `operator` | `keyword.operator` | `operator` |
| Comparison · `< 10` | `Operator` + `Text.Whitespace` + `Literal.Number.Integer` | `operator` + `plain` + `number` | `plain` + `constant.numeric` | `plain` + `number` |
| Interface doc · `Public interface` | `Comment.Multiline` | `comment` | `comment.block` | `comment` |
| Type variable · `'item` | `Name.Label` | `operator` + `plain` | `support.type` | `plain` |
| Optional argument · `~active` | `Operator` + `Name` | `operator` + `plain` | `punctuation.definition.keyword` + `variable` | `plain` |
| Type argument · `option<string>` | `Keyword.Type` + `Operator` + `Keyword.Type` + `Operator` | `plain` + `operator` + `tag` + `operator` | `variable` + `plain` + `variable` + `plain` | `plain` + `tag` + `plain` |
