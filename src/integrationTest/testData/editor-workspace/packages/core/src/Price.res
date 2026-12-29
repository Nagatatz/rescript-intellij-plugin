type currency = USD | EUR
let double = amount => amount * 2
let price = currency => switch currency {
| USD => 10
| EUR => 9
}
let base = double(price(USD))
let euroBase = double(price(EUR))
