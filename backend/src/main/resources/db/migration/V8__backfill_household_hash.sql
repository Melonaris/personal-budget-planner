-- Tax tables saved before V7 have no household_hash, so they could not serve as an estimate.
-- The old profile hash was sha256(civil status | denomination | children | partner income | wealth); a scenario of
-- the same user and municipality that still produces exactly that hash tells which household the table is for.
-- The new household hash is sha256(civil status | denomination | children | partner income) (see TaxProfile).
-- Numbers are written without trailing zeros, like BigDecimal.stripTrailingZeros().toPlainString() in Java.

update tax_table t
set household_hash = encode(sha256(convert_to(
        s.tax_civil_status || '|' || s.tax_denomination || '|' || s.tax_children || '|'
            || coalesce(trim_scale(s.tax_partner_income)::text, ''), 'UTF8')), 'hex')
from scenario s
where t.household_hash is null
  and s.user_id = t.user_id
  and s.municipality_id = t.municipality_id
  and t.profile_hash = encode(sha256(convert_to(
        s.tax_civil_status || '|' || s.tax_denomination || '|' || s.tax_children || '|'
            || coalesce(trim_scale(s.tax_partner_income)::text, '') || '|'
            || coalesce(trim_scale(s.tax_wealth)::text, ''), 'UTF8')), 'hex');
