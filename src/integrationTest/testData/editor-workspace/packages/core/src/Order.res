module Fee = {
  let add = amount => amount + 2
}

let total = Fee.add(Price.double(Price.base))
