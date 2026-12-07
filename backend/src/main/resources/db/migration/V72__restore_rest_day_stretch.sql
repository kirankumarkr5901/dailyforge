-- Brings the Rest Day Stretch back to the Mobility page for anyone who removed it (owner
-- request, after removing every flow). Its earlier finished days were deleted with the
-- removal and don't come back; it starts again at "Done 0 times".
DELETE FROM removed_builtin WHERE kind = 'MOBILITY' AND code = 'REST';
