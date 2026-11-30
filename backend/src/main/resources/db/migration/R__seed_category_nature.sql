-- Repeatable · essential-vs-discretionary taxonomy seed (Phase 7 Advisor). Reference
-- data: how the advisor splits spend into "necessary" vs "nice-to-have" when it answers
-- "what was necessary" and computes the essential baseline behind affordability. A row
-- with subcategory '' is the CATEGORY DEFAULT; a specific-subcategory row overrides it
-- (e.g. Health/Fitness is essential, but a gym membership is discretionary). Re-runs on
-- checksum change; ON CONFLICT DO NOTHING keeps it idempotent.
INSERT INTO category_nature (category, subcategory, nature) VALUES
    -- Category defaults ('' subcategory).
    ('Bills',            '', 'essential'),
    ('Eat Out/Order',    '', 'discretionary'),
    ('Groceries',        '', 'essential'),
    ('Health/Fitness',   '', 'essential'),
    ('Home',             '', 'essential'),
    ('Investment',       '', 'essential'),
    ('Miscellaneous',    '', 'discretionary'),
    ('Rent',             '', 'essential'),
    ('Shopping & Salon', '', 'discretionary'),
    ('Transport',        '', 'essential'),
    ('Utilities',        '', 'essential'),
    -- Subcategory overrides (differ from the category default).
    ('Bills',            'Subscriptions',          'discretionary'),
    ('Health/Fitness',   'Gym/Membership',         'discretionary'),
    ('Health/Fitness',   'Sports/Coaching',        'discretionary'),
    ('Health/Fitness',   'Supplements',            'discretionary'),
    ('Home',             'Decor',                  'discretionary'),
    ('Home',             'Furniture & Appliances', 'discretionary'),
    ('Miscellaneous',    'Fees & Charges',         'essential'),
    ('Shopping & Salon', 'Books/Courses',          'essential')
ON CONFLICT (category, subcategory) DO NOTHING;
