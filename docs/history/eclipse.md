# Eclipse setup for Parchment 1.x

Emir Hasanbegovic published this tutorial in the original project wiki in April 2014.
For current Parchment releases (2.x/3.x), use the [current build instructions](../../README.md#building-from-source).

Check out the following tutorial for getting the sample app running on Eclipse:

<p dir="ltr">In a terminal window, cd into your workspace directory.</p>
<p dir="ltr"> If you are not sure which workspace directory is yours, feel free to create a new folder.</p>
<p dir="ltr">Clone the repository as follows:</p>
`
git clone git@github.com:EmirWeb/parchment.git
`
<p dir="ltr"><strong>1) Open Eclipse, right click on the Package Explorer and import </strong></p>
<p dir="ltr"><img alt="" src="https://lh3.googleusercontent.com/SYCl-o9rDellgItQu-gKcxOhc6Du6Bk3xWp8w4AFOryPotbvgI0-Qg2dQtbpi-mHwsQwtMMQWxLvkzNpNqzV-7dHZfTx-irDfv_k_0FUKYZ3cNkXoa-OjQLmFu8Rtn9bXg" width="468px;" height="411px;" /></p>
<strong>2) Choose “Existing Android Code Into Workspace”:</strong>
<p dir="ltr"><img alt="" src="https://lh3.googleusercontent.com/5M_rlE4bNn4bIoMcMNCFtm-251pec-fEZMFoz3CxEnFG15wQvOPuZCT2fOqiBQOdwTh9EF37LEjcReQjsARhWIGdVmPjcaBnmSdFQ-WCL52VwhdC20hQLBtobvbZp2KV8Q" width="535px;" height="559px;" /></p>
<p dir="ltr"><strong>3) Select “Browse” and navigate to where you cloned the repository</strong></p>
<p dir="ltr"><img alt="" src="https://lh4.googleusercontent.com/g1Gnnx9PVhODK-WXKlbys4bx6zVWiO9WKa5hJpbbnanZkS6dcNAjMRGIJwZQcn6VZ5vnr_YhNGmaKC-d1772IsvUk-l4uUzSndvNv9hXSevl24UfcQJq4VlarSK0ZpxmSg" width="574px;" height="570px;" /></p>
<strong>4) Select the directory and click “Finish”</strong>
<p dir="ltr"><img alt="" src="https://lh4.googleusercontent.com/29m4aIs9Hqk_Fzzh6wO8oAwWjUz0amNzlJwZExozDopTRU1hS2vwBqW5SXpvoyxcc3MBpTwYwxWn5u3Pxl66D_AeyasKaX7SHneG9b1BuZC3z44Z-L-oSUyJl-0Yqn6jJw" width="560px;" height="562px;" /></p>
<p dir="ltr"><strong>5) Then go to “Properties”</strong></p>
<p dir="ltr"><img alt="" src="https://lh6.googleusercontent.com/ApmYO552D7hYbcDkM-aO4WtC6IZ-PEzPkECMnHvTo-vdRxDXUEMW2_H-BOFfNcRT5FgjXGrhfAZ3FFKk5Lgz6-GAxLeP0MKgdXjP30fm4Jb0tp6rIaBuLf0sXiScy4YBdA" width="439px;" height="666px;" /></p>
<p dir="ltr"><strong>6) Remove the current ‘library/src’ folder and select “Add Folder…”</strong></p>
<p dir="ltr"><img alt="" src="https://lh3.googleusercontent.com/DVXFc8iLMSQprv_1RH8nW9FgEME_fvLxBXWlP2W2UMZ30c9B7JGAwPl0yf0U8rybVYpjcwm-gNQWyuo-D-Wy98Ef8D4nXNkiw26yJ6pCJJ60rjZ_TE_i5jE-LOsovQuqrg" width="624px;" height="428px;" /></p>
<p dir="ltr"><img alt="" src="https://lh5.googleusercontent.com/pHJWZ35v6jiYliHMYP3FTiv2DKScoOoyCAukCQf2QlwZUn7sEg3P2WyQPI-Ujx6_vCX-brjvELYydsQ595-44Nf7yJnKElvc8V6IUHdBU6rurOOrT_in9lleJp9SKOBu2g" width="624px;" height="433px;" /></p>
<p dir="ltr"><strong>7) Select the ‘java’ folder under the src/main directory. This will point Eclipse to the correct spot for the java src code.</strong></p>
<p dir="ltr"><img alt="" src="https://lh6.googleusercontent.com/a2jwvnhNxSQUh6aYHaPasl8IyC10puqpKQBZ3T3bm261m8sg6-OtQo1KkufrRIow6B2JFhNGGyGA8tafChaUBuGXQjQViPzQB5qDfiwiU-k77n-fteGrq-BWzPC3CBLFvA" width="416px;" height="447px;" /></p>
<strong>8) Finally, open “Properties” again, under Android check the box to make this project a library.</strong>
<p dir="ltr"><img alt="" src="https://lh4.googleusercontent.com/fqKoZWc69-hmiuhKkhvyqXC2lJUoM2xl_rdpdRmOI_zpqc6dUxv9CUOJ14YyXalW03r3fYd5Zt-03651qlc5OKAIJm0-tmsQx1aakU0Gk5rqycqpSt2I1p5HqZZffTtdgA" width="606px;" height="958px;" /></p>
<p dir="ltr"><strong>9) Next step is to import the sample from the same cloned repository. Follow steps 1 through 7 for the sample project.</strong></p>
<p dir="ltr"><img alt="" src="https://lh6.googleusercontent.com/R6LWqa8k2eVCMAFq9v8gxFYloTIxjxLG0bG9EOX94C7syfa7kWPpPFGQgYTani6tjXGURj4R1zlfZjKjWQv61gGMnE7XLA-LpgMmrApWdE0rPVvq_n1Y5T_X4brW2UHsww" width="570px;" height="563px;" /></p>
<strong> 10) Then under the Android Properties, click “Add” in the library area.</strong>
<p dir="ltr"><img alt="" src="https://lh6.googleusercontent.com/3V9lCu7AoVqXu9okvEb6lFY0fJX5wM7gNlzLn3ykgaBz__Rmg9f5-gCnyRUN9fYsQL98JqHr0tNEI4wAn1vWgSC-TwIBPXP_6F5cgOtW-xylkwUg2WieDrUm52ZrhuVFQw" width="624px;" height="721px;" /></p>
<p dir="ltr"><strong>11) And select “library” as a library reference.</strong></p>
<p dir="ltr"><img alt="" src="https://lh5.googleusercontent.com/S4vxfMIGqJOcPoqLLIYb3dhFugEgA-TaCA04-3vskO_HvHyBD3jP4QC8XDTwgH5ZfMal5gBS6cbMGw6erZenqIdHpDuZFCKFpMifqh6WywSHEPxJLJY4ftUlmwLNU7I0pg" width="431px;" height="406px;" /></p>
<p dir="ltr"><img alt="" src="https://lh5.googleusercontent.com/Q1DTDphM3UAYz2GbCYxU4wQ91sV--KyG-8l3UXgkOMcqF0OONXKPLLhJZk3RRcGwzkZGjLdVJDIqD7Bm2vUyiUtVYDdGaVuJE1dYGIYR9Wx58sL2oczYUPWPIGcd7L7j8A" width="624px;" height="756px;" /></p>
<p dir="ltr"><strong>12) Then go to <a href="http://square.github.io/picasso/">http://square.github.io/picasso/</a> and download the Picasso jar. Once you have that, create a new folder underneath the sample app entitled “libs” and put the jar inside</strong></p>
<p dir="ltr"><img alt="" src="https://lh5.googleusercontent.com/OGHBZUQEF-9tziFquO8YK-0d7EnwT2Hv-8JMfMC2nmDhk2i6WB2wf9GW_l1JxGIl-lhCP5f6veFoINef2LnoomsSuazaY5hrnO2Kwia_8-lvuFB927xO00Gvfiu3CF9Xsw" width="624px;" height="397px;" /></p>
<p dir="ltr"><img alt="" src="https://lh4.googleusercontent.com/fNXfmaFdRLOdvuMRx-ttlV_eluJ4AzfyFVKbTCMnJX6YVmDRhR8VJY5L53wLc9htaHQrtIKq7F3FCvR0E-EKOBTVoRPQ3Icpb-dymV59w7_wpXw3N4aJzZTDnOTYXgKovg" width="567px;" height="614px;" /></p>
<p dir="ltr"><img alt="" src="https://lh5.googleusercontent.com/ZuEm6DR4WfXQbwv15cSsl0r51ehcwb1yufp-Q-2R0vAnQse-VhMZuP8L80mC9b0cxQFzXNUMw5i9LvwNrVoj6jeMKftDvxz5uxSSiHne7n0OVtOlUQpvfjh_lHrcB8pk5w" width="429px;" height="465px;" /></p>
<strong>13) Once you are finished all the above steps, remember to do a project clean.</strong>
<p dir="ltr"><img alt="" src="https://lh6.googleusercontent.com/AB-ZUkEdww8qYMlLKJkH6cfz9ULRM2Jq4ORNOl-VxdlYECgR_nAmQUz_8fo7obPQnvxA8eGM_Hzl0VZhvDL-29ID5oA8vDZtqUbs390U8_oLfOQ-MS-w4C6oHYiW_eFwxA" width="358px;" height="284px;" /></p>
