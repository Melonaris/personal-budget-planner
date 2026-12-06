-- Fixbetrag positions (PRIMARY, e.g. Saeule 3a) always counted as essential costs; now it is the switch, so existing ones keep counting
update savings_target set essential = true where kind = 'PRIMARY';
-- the switch exists for Fixbetrag only
update savings_target set essential = false where kind <> 'PRIMARY';
