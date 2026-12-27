/* outer /* inner */ still_comment */
let afterComment = true // line_comment

type wrapper<'item> = Box('item)
let \"switch" = 'A'
let newline = '\n'
let label = "/* not_comment */"
let color = #green
let status = #404
let mixed = (0x2A, 0b1011, 1_000, 1.25e-3, 0x1.fp2)

@module("node:path") external basename: string => string = "basename"
let greet = (~user, ~active=true) =>
  `Welcome ${if active {
      user
    } else {
      "visitor"
    }}!`

let view = name =>
  <section id="intro">
    <Badge text={name} />
  </section>
let ready = async value => await value
let first = items => items->Array.get(0)
let check = n => n < 10 && n > 0
let route = input =>
  switch input {
  | Some(value) => value
  | None => "fallback"
  }
