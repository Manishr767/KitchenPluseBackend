# Ingredient cost module

This extension supports KRW inventory valuation and recorded purchases. It is not an accounting or invoice system, and it does not infer actual purchases from internal requests or dispatches.

- Admin/central-office staff record prices per stock unit and actual branch purchases in Ingredient costs. Prices are append-only, latest price is used in estimated stock valuation. Only admins can void an incorrect purchase with a reason; the original record remains.
- A purchase key makes a repeated submission idempotent. A void excludes a record from purchase totals, not from the audit ledger. Purchase date uses Korea's calendar.
- Latest recorded active-ingredient stock × latest recorded price, rounded to KRW per line, yields an estimate; unrecorded stock stays unknown. Missing prices leave total value incomplete, and a separately labeled subtotal only sums priced lines.
- Purchase totals use each stored actual line's price × quantity, excluding voided lines. Purchase records do not count tax, discounts or fees not explicitly included in the unit price.
- Finance queries require ADMIN or CENTRAL_OFFICE_STAFF. All assistant queries remain fixed parameterized SELECTs and read-only. The model (optional) cannot write records.
- Try: "total cost", "list of ingridient", "ingredient prices", "purchase cost this month", "purchase cost from 2027-01-01 to 2027-01-02", "purchase history last 30 days", and "what about Riverside?" after a scoped query. No provider key is enabled by default.
- Production migration V8 only creates empty tables. Preview branch separately adds fictional data from its dedicated Docker image. Production release requires review and explicit approval.
