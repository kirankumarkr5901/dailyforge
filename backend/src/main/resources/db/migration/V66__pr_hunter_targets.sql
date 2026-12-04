-- PR Hunter's monthly levels (owner request): 3, 5 and 10 personal records.
UPDATE badge SET threshold = 3, criteria = 'Set 3 personal records this month.' WHERE code = 'MONTH_PR_1';
UPDATE badge SET threshold = 5, criteria = 'Set 5 personal records this month.' WHERE code = 'MONTH_PR_2';
UPDATE badge SET threshold = 10, criteria = 'Set 10 personal records this month.' WHERE code = 'MONTH_PR';
